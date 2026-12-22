package app.cricket.ai;

import static app.cricket.match.Scoring.*;
import static app.cricket.match.Scoring.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class HybridAskTest {
    private final ObjectMapper json = new ObjectMapper();
    private final State start = demo();
    private final String question = "How is the match going?";
    private final MatchContext context = MatchContext.build(start,List.of());

    @Test void rollingLimitsAndDisabledMode() {
        Clock clock = mock(Clock.class);
        when(clock.millis()).thenReturn(0L,1L,2L,60000L,60001L,86400000L);
        var budget = new HybridAsk.Budget(clock,2,3);
        budget.reserve();
        budget.reserve();
        assertEquals(60,assertThrows(Provider.QuotaExceeded.class,budget::reserve).seconds);
        budget.reserve();
        assertEquals(86340,assertThrows(Provider.QuotaExceeded.class,budget::reserve).seconds);
        budget.reserve();
        assertThrows(Provider.Unavailable.class,new HybridAsk.Budget(clock,0,3)::reserve);
    }

    @Test void contextTracksInningsExtrasAndPartnerships() {
        var balls = new ArrayList<Ball>();
        State state = start;
        for (var outcome : List.of(FOUR,WIDE,WICKET,WICKET,WICKET,WICKET,WICKET,WICKET,WICKET,WICKET,WICKET,WICKET,NO_BALL,TWO)) {
            var next = apply(state,outcome,Instant.EPOCH);
            state = next.state();
            balls.add(next.ball());
        }
        var facts = MatchContext.build(state,balls).facts();
        assertTrue(facts.get("i1_bat_Asha").contains("4 runs"));
        assertTrue(facts.get("i1_bowl_Dev").contains("5 runs"));
        assertTrue(facts.get("i1_falls").contains("5/10"));
        assertTrue(facts.get("i2_score").contains("3/0"));
        assertTrue(facts.get("stand").contains("3 runs"));
        assertTrue(facts.get("chase").contains("need 3 from 119"));
        assertTrue(facts.get("recent").contains("1 legal balls: 3 runs"));
        assertTrue(facts.get("latest0").contains("2 runs"));
        assertFalse(facts.toString().contains("pending"));
    }

    @Test void requiresEvidenceAndDiscardsUnsupportedNumbers() {
        var result = json.createObjectNode().put("intent","ANALYSIS").put("analysis","Goa have 999 runs.");
        result.putArray("evidence").add("score");
        assertEquals("Match facts: "+MatchContext.score(start),HybridAsk.render(result,context.facts()));
        result.put("analysis","The match is just getting started.");
        assertTrue(HybridAsk.render(result,context.facts()).startsWith("AI analysis:"));
        result.putArray("evidence").add("invented");
        assertEquals(Statistics.UNKNOWN,HybridAsk.render(result,context.facts()));
        result.putArray("evidence");
        assertEquals(Statistics.UNKNOWN,HybridAsk.render(result,context.facts()));
        result.put("extra","bad");
        result.putArray("evidence").add("score");
        assertEquals(Statistics.UNKNOWN,HybridAsk.render(result,context.facts()));
    }

    @Test void concurrentFansShareOneCallAndNextBallInvalidatesTheCache() throws Exception {
        var provider = mock(Provider.class);
        var stats = mock(Statistics.class);
        when(provider.configured()).thenReturn(true);
        when(provider.savingQuota()).thenReturn(true);
        when(stats.context(any())).thenAnswer(inv -> MatchContext.build(inv.getArgument(0),List.of()));
        var result = json.createObjectNode().put("intent","FACTS");
        result.putArray("evidence").add("score");
        when(provider.ask(eq(question),anyMap())).thenAnswer(inv -> {
            Thread.sleep(80);
            return result;
        });
        var service = new HybridAsk(provider,stats,Clock.systemUTC(),2,2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var responses = new ArrayList<Future<String>>();
            for (int i=0;i<50;i++) responses.add(pool.submit(() -> service.answer(question,start)));
            for (var f : responses) assertEquals(MatchContext.score(start),f.get(3,TimeUnit.SECONDS));
        }
        assertEquals(MatchContext.score(start),service.answer(question,start));
        verify(provider,times(1)).ask(eq(question),anyMap());
        var next = apply(start,FOUR,Instant.EPOCH).state();
        assertEquals(MatchContext.score(next),service.answer(question,next));
        assertTrue(service.answer("Compare both teams",next).startsWith("AI analysis unavailable."));
        verify(provider,times(2)).ask(anyString(),anyMap());
    }

    @Test void cooldownSkipsProviderAndLocalQueriesRemainAvailable() throws Exception {
        var provider = mock(Provider.class);
        var stats = mock(Statistics.class);
        when(stats.context(start)).thenReturn(context);
        when(provider.configured()).thenReturn(true);
        when(provider.cooldownSeconds()).thenReturn(180L);
        var service = new HybridAsk(provider,stats,Clock.systemUTC(),1,1);
        assertTrue(service.answer(question,start).contains(MatchContext.score(start)));
        assertEquals(180,assertThrows(Provider.QuotaExceeded.class,()->service.answer("Other?",start)).seconds);
        verify(provider,never()).ask(anyString(),anyMap());
    }
}
