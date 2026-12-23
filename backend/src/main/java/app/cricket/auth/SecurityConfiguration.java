package app.cricket.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

@Configuration
public class SecurityConfiguration {
    @Bean
    @org.springframework.context.annotation.Profile("hub")
    @org.springframework.core.annotation.Order(1)
    SecurityFilterChain socketsOnly(HttpSecurity http) throws Exception {
        return http.securityMatcher("/api/**").authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.GET,"/api/health").permitAll().anyRequest().denyAll()).build();
    }

    @Bean
    BCryptPasswordEncoder passwords() { return new BCryptPasswordEncoder(12); }

    @Bean
    SecurityFilterChain security(HttpSecurity http, Tokens tokens, ObjectMapper mapper) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, error) -> {
            response.setStatus(401);
            response.setHeader("WWW-Authenticate", "Bearer");
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), Map.of("error", Map.of(
                "code", "UNAUTHORIZED", "message", "A valid bearer token is required.")));
        };
        AccessDeniedHandler forbidden = (request, response, error) -> {
            response.setStatus(403);
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), Map.of("error", Map.of(
                "code", "FORBIDDEN", "message", "Access denied.")));
        };
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt ->
            List.of(new SimpleGrantedAuthority("ROLE_" + jwt.getClaimAsString("role"))));

        // The API accepts bearer headers only. No session or cookie authentication.
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/ws", "/api/health", "/api/matches", "/api/matches/*/balls", "/api/matches/*/leaderboard", "/api/matches/*/chat", "/api/matches/demo/analysis").permitAll()
                .requestMatchers(HttpMethod.GET,"/api/matches/demo/predictions/mine").hasAnyRole("fan","admin")
                .requestMatchers(HttpMethod.GET,"/api/admin/sockets").hasRole("admin")
                .requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/matches/*/predictions", "/api/matches/*/chat", "/api/matches/*/ask").hasAnyRole("fan","admin")
                .requestMatchers(HttpMethod.POST, "/api/matches/*/simulate").hasRole("admin")
                .anyRequest().denyAll())
            .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
            .oauth2ResourceServer(o -> o.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden)
                .jwt(j -> j.decoder(tokens.decoder()).jwtAuthenticationConverter(converter)))
            .build();
    }
}
