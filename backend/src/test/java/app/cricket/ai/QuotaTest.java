package app.cricket.ai;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class QuotaTest {
    @Test void cooldownAppliesAcrossOperationsAndHonorsRetryAfter() throws Exception {
        var hits = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange -> {
            hits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().set("Retry-After","180");
            exchange.sendResponseHeaders(429,-1);
            exchange.close();
        });
        server.start();
        var provider = new ChatCompletionsProvider(new ObjectMapper(),
            "http://127.0.0.1:"+server.getAddress().getPort(),"test","test");
        try {
            assertThrows(Provider.QuotaExceeded.class,()->provider.commentary(1,List.of("Dot ball.")));
            assertTrue(provider.cooldownSeconds()>=178);
            assertThrows(Provider.QuotaExceeded.class,()->provider.ask("Score?",java.util.Map.of()));
            assertThrows(Provider.QuotaExceeded.class,()->provider.moderate("Hello"));
            assertEquals(1,hits.get());
        } finally { provider.close(); server.stop(0); }
    }

    @Test void askDoesNotRetryProviderErrorsOrSpendAgainOnRateLimit() throws Exception {
        var hits = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(hits.incrementAndGet()==1 ? 503 : 429,-1);
            exchange.close();
        });
        server.start();
        var provider = new ChatCompletionsProvider(new ObjectMapper(),
            "http://127.0.0.1:"+server.getAddress().getPort(),"test","test");
        try {
            var facts = java.util.Map.of("score","Goa are 10/1.");
            assertThrows(Provider.Unavailable.class,()->provider.ask("Why?",facts));
            assertEquals(1,hits.get());
            assertThrows(Provider.QuotaExceeded.class,()->provider.ask("Why?",facts));
            assertThrows(Provider.QuotaExceeded.class,()->provider.ask("Again?",facts));
            assertEquals(2,hits.get());
        } finally { provider.close(); server.stop(0); }
    }

    @Test void exactQuestionsOnly() {
        assertEquals("SCORE",LocalQuestions.classify("What's the current score?").get("intent").asText());
        var top = LocalQuestions.classify("Who is the top scorer in the first innings?");
        assertEquals("TOP_SCORER",top.get("intent").asText());
        assertEquals(1,top.get("innings").asInt());
        assertEquals("asha",LocalQuestions.classify("How many runs has Asha scored?").get("player").asText());
        assertNull(LocalQuestions.classify("Who won yesterday?"));
        assertNull(LocalQuestions.classify("Score in game 42"));
    }
}
