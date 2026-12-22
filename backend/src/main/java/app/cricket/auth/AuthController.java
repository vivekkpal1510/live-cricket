package app.cricket.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final Accounts accounts;

    AuthController(Accounts accounts) { this.accounts = accounts; }

    @PostMapping("/signup")
    Accounts.Session signup(@RequestBody JsonNode body) {
        if (body.size() != 3 || !body.path("name").isTextual()) throw new Accounts.InvalidInput();
        return accounts.signup(credentials(body), body.get("name").textValue());
    }

    @PostMapping("/login")
    Accounts.Session login(@RequestBody JsonNode body) {
        if (body.size() != 2) throw new Accounts.InvalidInput();
        return accounts.login(credentials(body));
    }

    private Accounts.Credentials credentials(JsonNode body) {
        if (!body.path("email").isTextual() || !body.path("password").isTextual()) {
            throw new Accounts.InvalidInput();
        }
        return new Accounts.Credentials(body.get("email").textValue(), body.get("password").textValue());
    }

    @ExceptionHandler({Accounts.InvalidInput.class, HttpMessageNotReadableException.class})
    ResponseEntity<?> invalid() {
        return error(400, "INVALID_INPUT", "Check the email, password and required fields.");
    }

    @ExceptionHandler(Accounts.EmailTaken.class)
    ResponseEntity<?> duplicate() {
        return error(409, "EMAIL_TAKEN", "That email is already registered.");
    }

    @ExceptionHandler(Accounts.InvalidLogin.class)
    ResponseEntity<?> unauthorized() {
        return error(401, "INVALID_CREDENTIALS", "Incorrect email or password.");
    }

    private ResponseEntity<?> error(int status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", Map.of("code", code, "message", message)));
    }
}
