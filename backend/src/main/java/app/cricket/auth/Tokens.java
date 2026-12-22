package app.cricket.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
public class Tokens {
    private static final String ISSUER = "live-cricket";
    private static final Duration LIFETIME = Duration.ofHours(1);
    private final Clock clock;
    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;

    public Tokens(@Value("${JWT_SECRET:}") String secret, Clock clock) {
        this.clock = clock;
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || bytes.length < 32) {
            throw new IllegalStateException("Configure JWT_SECRET with at least 32 random bytes");
        }
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var time = new JwtTimestampValidator(Duration.ZERO);
        time.setClock(clock);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(time,
            new JwtIssuerValidator(ISSUER),
            new JwtClaimValidator<Instant>("exp", exp -> exp != null && exp.isAfter(clock.instant())),
            new JwtClaimValidator<String>("sub", id -> id != null && !id.isBlank()),
            new JwtClaimValidator<String>("role", role -> "fan".equals(role) || "admin".equals(role))));
    }

    String issue(String id, String role) {
        Instant now = clock.instant();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(id).issuedAt(now)
            .expiresAt(now.plus(LIFETIME)).claim("role", role).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public JwtDecoder decoder() { return decoder; }
}
