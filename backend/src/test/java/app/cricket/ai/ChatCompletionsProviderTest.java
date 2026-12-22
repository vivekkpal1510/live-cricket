package app.cricket.ai;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ChatCompletionsProviderTest {
    @Test void rejectsUnconfiguredProvider() {
        var provider = new ChatCompletionsProvider(new ObjectMapper(),"","","");
        try {
            assertThrows(Provider.Unavailable.class,()->provider.moderate("hello"));
        } finally { provider.close(); }
    }

    @Test void rejectsIncompleteAmbiguousAndInvalidDecisions() throws Exception {
        var json = new ObjectMapper();
        var reply = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = reply.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        var provider = new ChatCompletionsProvider(json,
            "http://127.0.0.1:"+server.getAddress().getPort(),"automated-test","test");
        try {
            for (String body : List.of("not json","{}","{\"choices\":[]}","{\"choices\":[{}]}")) {
                reply.set(body);
                assertThrows(Provider.Unavailable.class,()->provider.moderate("hello"));
            }
            for (String content : List.of("null","[]","{\"allow\":1}","{\"allow\":true,\"other\":0}","not json")) {
                reply.set(json.writeValueAsString(Map.of("choices",List.of(Map.of(
                    "finish_reason","stop","message",Map.of("content",content))))));
                assertThrows(Provider.Unavailable.class,()->provider.moderate("hello"));
            }
        } finally { provider.close(); server.stop(0); }
    }
}
