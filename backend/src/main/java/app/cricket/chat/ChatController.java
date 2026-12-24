package app.cricket.chat;

import app.cricket.ai.Provider;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matches/{id}/chat")
class ChatController {
    private final ChatService chat;
    private final ChatLimit limit;

    ChatController(ChatService chat, ChatLimit limit) {
        this.chat = chat;
        this.limit = limit;
    }

    @PostMapping
    ResponseEntity<?> post(@PathVariable String id, @RequestBody JsonNode body, Authentication auth)
            throws InterruptedException {
        if (!"demo".equals(id)) return unknown();
        if (body.size()!=1 || !body.path("text").isTextual()) return invalid();
        String text = body.get("text").textValue();
        if (text.isBlank() || text.codePointCount(0,text.length()) > 500) return invalid();
        long retry = limit.retryMillis(auth.getName());
        if (retry>0) return ResponseEntity.status(429)
            .header("Retry-After", Long.toString((retry+999)/1000))
            .body(error("RATE_LIMITED","Please wait before posting again."));
        try {
            return ResponseEntity.ok(Map.of("message",chat.post(auth.getName(),text.strip())));
        } catch (ChatService.Blocked blocked) {
            return ResponseEntity.status(422).body(error("CHAT_BLOCKED","Please rephrase your message."));
        } catch (Provider.QuotaExceeded limit) {
            return ResponseEntity.status(503).header("Retry-After",Long.toString(limit.seconds))
                .body(error("MODERATION_UNAVAILABLE","AI quota reached. Message not sent. Retry in "+limit.seconds+" seconds."));
        } catch (Provider.Unavailable unavailable) {
            long retryAfter = chat.moderationRetrySeconds();
            var response = ResponseEntity.status(503);
            if (retryAfter > 0) response.header("Retry-After",Long.toString(retryAfter));
            return response.body(error("MODERATION_UNAVAILABLE",retryAfter > 0
                ? "AI moderation is paused. Retry in "+retryAfter+" seconds."
                : "Moderation is unavailable. Try again later."));
        }
    }

    @GetMapping
    ResponseEntity<?> history(@PathVariable String id, @RequestParam(required=false) String limit) {
        if (!"demo".equals(id)) return unknown();
        try {
            int count = limit == null ? 50 : Integer.parseInt(limit);
            if (count<1) throw new NumberFormatException();
            return ResponseEntity.ok(Map.of("messages",chat.recent(count)));
        } catch (NumberFormatException invalid) {
            return ResponseEntity.badRequest().body(error("INVALID_LIMIT","Use a positive integer limit."));
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> invalid() {
        return ResponseEntity.badRequest().body(error("INVALID_CHAT","Enter 1 to 500 characters."));
    }

    private ResponseEntity<?> unknown() {
        return ResponseEntity.status(404).body(error("MATCH_NOT_FOUND","Unknown match."));
    }

    private Map<String,?> error(String code,String message) {
        return Map.of("error",Map.of("code",code,"message",message));
    }
}
