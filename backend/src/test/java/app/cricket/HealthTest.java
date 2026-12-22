package app.cricket;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import app.cricket.auth.SecurityConfiguration;
import app.cricket.auth.Tokens;
import java.time.Clock;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = CricketApplication.class, properties = "JWT_SECRET=${random.uuid}")
@Import({SecurityConfiguration.class, Tokens.class})
class HealthTest {
    @TestConfiguration
    static class TestClock {
        @Bean Clock clock() { return Clock.systemUTC(); }
    }

    @Test
    void publicHealth(@Autowired MockMvc client) throws Exception {
        client.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(content().string("{\"status\":\"ok\"}"));
    }
}
