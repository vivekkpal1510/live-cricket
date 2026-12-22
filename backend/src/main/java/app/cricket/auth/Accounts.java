package app.cricket.auth;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.annotation.PostConstruct;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class Accounts {
    record Credentials(@NotBlank @Email @Size(max=254) @Pattern(regexp=".+@.+[.].+") String email,
                       @NotBlank @Size(min=8, max=72) String password) {
        Credentials {
            if (email != null) email = email.strip().toLowerCase(Locale.ROOT);
        }

        @Override public String toString() { return "[credentials]"; }
    }

    @Document("users")
    private record Account(String id, String email, String name, String role,
                           @JsonIgnore String passwordHash, Instant createdAt) {}
    record User(String id, String email, String name, String role) {}
    record Session(String token, User user) {}
    static class InvalidInput extends RuntimeException {}
    static class InvalidLogin extends RuntimeException {}
    static class EmailTaken extends RuntimeException {}

    private final MongoTemplate db;
    private final BCryptPasswordEncoder passwords;
    private final Tokens tokens;
    private final Validator validator;
    private final Clock clock;
    private final String dummyHash;

    @Value("${ADMIN_EMAIL:}") private String adminEmail;
    @Value("${ADMIN_PASSWORD:}") private String adminPassword;

    Accounts(MongoTemplate db, BCryptPasswordEncoder passwords, Tokens tokens, Validator validator, Clock clock) {
        this.db = db;
        this.passwords = passwords;
        this.tokens = tokens;
        this.validator = validator;
        this.clock = clock;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @org.springframework.beans.factory.annotation.Value("${HUB_ONLY:false}")
    private boolean hubOnly;

    @PostConstruct
    void initialize() {
        if (hubOnly) return;
        db.indexOps(Account.class).createIndex(new Index().on("email", Sort.Direction.ASC).unique());
        Credentials admin = new Credentials(adminEmail, adminPassword);
        if (!valid(admin)) throw new IllegalStateException("Configure valid ADMIN_EMAIL and ADMIN_PASSWORD");
        // Changing deployment settings must not silently leave a second admin active.
        if (db.exists(query(where("role").is("admin").and("email").ne(admin.email)), Account.class)) {
            throw new IllegalStateException("ADMIN_EMAIL must match the previously seeded admin");
        }
        Account account = find(admin.email);
        if (account == null) {
            create(admin, "Admin", "admin");
        } else if (!account.role.equals("admin")) {
            throw new IllegalStateException("ADMIN_EMAIL conflicts with an existing fan");
        } else if (!passwords.matches(admin.password, account.passwordHash)) {
            db.save(new Account(account.id, account.email, account.name, account.role,
                passwords.encode(admin.password), account.createdAt));
        }
    }

    private boolean valid(Credentials input) {
        return validator.validate(input).isEmpty()
            && input.password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private Account find(String email) {
        return db.findOne(query(where("email").is(email)), Account.class);
    }

    private Account create(Credentials input, String name, String role) {
        Account account = new Account(UUID.randomUUID().toString(), input.email, name, role,
            passwords.encode(input.password), clock.instant());
        try {
            return db.insert(account);
        } catch (DuplicateKeyException conflict) {
            throw new EmailTaken();
        }
    }

    Session signup(Credentials input, String name) {
        if (!valid(input) || name.isBlank() || name.length() > 60 ||
            name.chars().anyMatch(Character::isISOControl)) throw new InvalidInput();
        return session(create(input, name.strip(), "fan"));
    }

    Session login(Credentials input) {
        if (!valid(input)) throw new InvalidInput();
        Account account = find(input.email);
        boolean matches = passwords.matches(input.password, account == null ? dummyHash : account.passwordHash);
        if (!matches || account == null) throw new InvalidLogin();
        return session(account);
    }

    private Session session(Account account) {
        var user = new User(account.id, account.email, account.name, account.role);
        return new Session(tokens.issue(account.id, account.role), user);
    }
}
