package app.cricket.prediction;

import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.Window;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matches/{id}")
class PredictionController {
    private final MatchEngine engine;

    private final Predictions predictions;

    PredictionController(MatchEngine engine, Predictions predictions) {
        this.engine = engine;
        this.predictions = predictions;
    }

    @GetMapping("/predictions/mine")
    ResponseEntity<?> mine(@PathVariable String id, Authentication auth) {
        if (!"demo".equals(id)) return unknown();
        return ResponseEntity.ok(Map.of("picks", predictions.history(auth.getName())));
    }

    @GetMapping("/leaderboard")
    ResponseEntity<?> leaderboard(@PathVariable String id) {
        if (!"demo".equals(id)) return unknown();
        return ResponseEntity.ok(engine.ranking());
    }

    @PostMapping("/predictions")
    ResponseEntity<?> predict(@PathVariable String id, @RequestBody JsonNode body, Authentication auth) {
        if (!"demo".equals(id)) return unknown();
        if (body.size() != 3 || !body.path("innings").isInt() || !body.path("over").isInt()
                || !body.path("bucket").isTextual()) return invalid();
        var window = new Window(body.get("innings").intValue(), body.get("over").intValue());
        if (window.innings() < 1 || window.innings() > 2 || window.over() < 1 || window.over() > 20)
            return invalid();
        try {
            var prediction = engine.predict(auth.getName(), window, body.get("bucket").textValue());
            return ResponseEntity.ok(Map.of("prediction",prediction));
        } catch (Predictions.Locked locked) {
            return error(409,"OVER_LOCKED","This over is not open for predictions.");
        } catch (DuplicateKeyException duplicate) {
            return error(409,"DUPLICATE_PREDICTION","You already predicted this over.");
        }
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, IllegalArgumentException.class})
    ResponseEntity<?> invalid() {
        return error(400,"INVALID_PREDICTION","Check the innings, over and bucket.");
    }

    private ResponseEntity<?> unknown() { return error(404,"MATCH_NOT_FOUND","Unknown match."); }

    private ResponseEntity<?> error(int status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error",Map.of("code",code,"message",message)));
    }
}
