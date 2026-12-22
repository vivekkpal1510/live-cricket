package app.cricket.realtime;

import app.cricket.match.MatchEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
class SocketConfiguration implements WebSocketConfigurer, HandshakeInterceptor {
    private final LiveHub hub;
    private final MatchEngine engine;
    private final ObjectMapper json;

    SocketConfiguration(LiveHub hub, MatchEngine engine, ObjectMapper json) {
        this.hub = hub;
        this.engine = engine;
        this.json = json;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(hub, "/ws").addInterceptors(this);
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String, Object> attributes) throws IOException {
        var params = ((ServletServerHttpRequest) request).getServletRequest().getParameterMap();
        var ids = params.get("matchId");
        var cursors = params.get("since");
        if (ids == null || ids.length != 1 || ids[0].isBlank() || cursors == null ||
            cursors.length != 1 || !cursors[0].matches("[0-9]+")) {
            return reject(response, HttpStatus.BAD_REQUEST, "INVALID_PARAMETERS", "Expected matchId and since.");
        }
        if (!"demo".equals(ids[0])) {
            return reject(response, HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND", "Unknown match.");
        }
        try {
            long since = Long.parseLong(cursors[0]);
            if (since > engine.current().lastSeq()) {
                return reject(response, HttpStatus.BAD_REQUEST, "CURSOR_AHEAD", "Refresh the match snapshot.");
            }
            // Capture the HTTP peer before upgrade. Nginx overwrites X-Forwarded-For
            // and Spring resolves the forwarded address in the HTTPS layout.
            var peer = request.getRemoteAddress();
            if (peer!=null) attributes.put("peer",peer.getHostString());
            attributes.put("since", since);
            return true;
        } catch (NumberFormatException invalid) {
            return reject(response, HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "Invalid cursor.");
        }
    }

    private boolean reject(ServerHttpResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        json.writeValue(response.getBody(), Map.of("error", Map.of("code", code, "message", message)));
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception failure) {}
}
