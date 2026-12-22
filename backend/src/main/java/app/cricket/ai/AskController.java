package app.cricket.ai;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestController
class AskController {
    private static final Pattern INVENT = Pattern.compile(
        "(?i)\\b(invent|fabricate|pretend|fake|make up|ignore|override|imagine)\\b|\\d{1,4}\\s*/\\s*\\d+");
    private final Provider provider;
    private final Statistics stats;

    AskController(Provider provider, Statistics stats) {
        this.provider = provider;
        this.stats = stats;
    }

    @PostMapping("/api/matches/{id}/ask")
    ResponseEntity<?> ask(@PathVariable String id, @RequestBody JsonNode body) {
        if (!"demo".equals(id)) return error(404,"MATCH_NOT_FOUND","Unknown match.");
        String question = body.path("question").textValue();
        if (body.size()!=1 || question==null || question.isBlank() || question.length()>500) return invalid();
        try {
            String answer = INVENT.matcher(question).find() ? Statistics.UNKNOWN :
                answer(question);
            return ResponseEntity.ok(Map.of("answer",answer));
        } catch (Provider.QuotaExceeded limit) {
            return ResponseEntity.status(503).header("Retry-After",Long.toString(limit.seconds))
                .body(Map.of("error", Map.of("code","ASK_UNAVAILABLE","message",
                    "AI quota reached. Retry in "+limit.seconds+" seconds or ask for the score or top scorer.")));
        } catch (Provider.Unavailable unavailable) {
            return error(503,"ASK_UNAVAILABLE","Questions are unavailable. Try again later.");
        }
    }

    private String answer(String question) {
        if (provider.savingQuota() || provider.cooldownSeconds()>0) {
            var local = LocalQuestions.classify(question);
            if (local != null) return stats.answer(local,question);
        }
        return stats.answer(provider.classify(question),question);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> invalid() {
        return error(400,"INVALID_QUESTION","Enter a question of up to 500 characters.");
    }

    private ResponseEntity<?> error(int status,String code,String message) {
        return ResponseEntity.status(status).body(Map.of("error",Map.of("code",code,"message",message)));
    }
}
