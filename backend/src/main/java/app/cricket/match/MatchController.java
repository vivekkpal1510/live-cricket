package app.cricket.match;

import app.cricket.simulator.Simulator;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matches")
class MatchController {
    private final MatchEngine engine;

    private final Simulator simulator;

    MatchController(MatchEngine engine, Simulator simulator) {
        this.engine = engine;
        this.simulator = simulator;
    }

    @PostMapping("/{id}/simulate")
    ResponseEntity<?> simulate(@PathVariable String id) {
        if (!"demo".equals(id)) return error(404, "MATCH_NOT_FOUND", "Unknown match.");
        return ResponseEntity.ok(Map.of("ball", simulator.advance()));
    }

    @GetMapping
    Map<String, ?> matches(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("X-Server-Time-Ms", Long.toString(System.currentTimeMillis()));
        return Map.of("matches", List.of(engine.current().snapshot()));
    }

    @GetMapping("/{id}/balls")
    ResponseEntity<?> balls(@PathVariable String id, @RequestParam MultiValueMap<String, String> params) {
        if (!"demo".equals(id)) return error(404, "MATCH_NOT_FOUND", "Unknown match.");
        List<String> values = params.getOrDefault("since", List.of("0"));
        if (values.size() != 1 || !values.getFirst().matches("[0-9]+")) return invalidCursor();
        long since;
        try {
            since = Long.parseLong(values.getFirst());
        } catch (NumberFormatException e) {
            return invalidCursor();
        }
        long through = engine.current().lastSeq();
        if (since > through) return error(400, "CURSOR_AHEAD", "Refresh the match snapshot.");
        return ResponseEntity.ok(Map.of("balls", engine.history(since, through)));
    }

    private ResponseEntity<?> invalidCursor() {
        return error(400, "INVALID_CURSOR", "Expected one non-negative integer cursor.");
    }

    private ResponseEntity<?> error(int status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message)));
    }
}
