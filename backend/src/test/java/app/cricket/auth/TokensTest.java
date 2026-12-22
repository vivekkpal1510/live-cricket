package app.cricket.auth;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

class TokensTest {
    private final Clock issued = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final String secret = UUID.randomUUID().toString();
    private final Tokens tokens = new Tokens(secret, issued);

    @Test
    void signedIdentityExpiresAtOneHour() {
        String token = tokens.issue("u1", "fan");
        var claims = tokens.decoder().decode(token);
        assertEquals("u1", claims.getSubject());
        assertEquals("fan", claims.getClaimAsString("role"));
        assertEquals(issued.instant().plusSeconds(3600), claims.getExpiresAt());
        var later = new Tokens(secret, Clock.fixed(claims.getExpiresAt(), ZoneOffset.UTC));
        assertThrows(JwtException.class, () -> later.decoder().decode(token));
    }

    @Test
    void rejectsInvalidSignatureAndUnknownRoles() {
        var other = new Tokens(UUID.randomUUID().toString(), issued);
        String token = other.issue("u1", "admin");
        assertThrows(JwtException.class, () -> tokens.decoder().decode(token));
        String unknown = tokens.issue("u1", "owner");
        assertThrows(JwtException.class, () -> tokens.decoder().decode(unknown));
    }

    @Test
    void failsOnMissingOrShortKey() {
        assertThrows(IllegalStateException.class, () -> new Tokens("", issued));
        assertThrows(IllegalStateException.class, () -> new Tokens("short", issued));
    }
}
