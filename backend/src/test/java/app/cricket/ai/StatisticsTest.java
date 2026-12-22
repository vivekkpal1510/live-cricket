package app.cricket.ai;

import static app.cricket.ai.Statistics.*;
import static app.cricket.match.Scoring.*;
import static app.cricket.match.Scoring.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class StatisticsTest {
    State state = demo();
    List<Ball> balls = new ArrayList<>();

    void bowl(Outcome... outcomes) {
        for (var outcome : outcomes) {
            var next = apply(state,outcome,Instant.EPOCH);
            state = next.state();
            balls.add(next.ball());
        }
    }

    String answer(String intent) {
        return format(new Request(intent,state.innings(),null),state,balls);
    }

    @Test void tiesAndExtras() {
        bowl(WIDE,SINGLE,NO_BALL,SINGLE);
        assertEquals("Asha and Mira are tied on 1.",answer("TOP_SCORER"));
        assertEquals("Asha has scored 1.",format(new Request("BATTER_RUNS",1,"asha"),state,balls));
        assertEquals(UNKNOWN,format(new Request("BATTER_RUNS",1,"Ghost"),state,balls));
        assertEquals("Goa are 4/0.",answer("SCORE"));
        assertEquals("Run rate 12.00 per over.",answer("RUN_RATE"));
        assertEquals("0.2 overs bowled.",answer("OVERS"));
        assertEquals(UNKNOWN,answer("TARGET"));
        assertEquals(UNKNOWN,answer("RUNS_REQUIRED"));
        assertEquals(UNKNOWN,answer("LAST_OVER"));
        bowl(DOT,WICKET,DOT,DOT,SIX);
        assertEquals("Over 1 produced 4 runs.",answer("LAST_OVER"));
        assertEquals("Goa have lost 1 wicket.",answer("WICKETS"));
        assertTrue(answer("LATEST_DELIVERY").contains("6 runs"));
    }

    @Test void bowlingLeaders() {
        assertEquals("BEST_BOWLER",LocalQuestions.classify("which is best bolwer till now ?").path("intent").asText());
        assertEquals(1,LocalQuestions.classify("Who is the best bowler in the first innings?").path("innings").asInt());
        assertTrue(answer("BEST_BOWLER").contains("No deliveries"));
        bowl(WIDE,NO_BALL);
        assertTrue(answer("BEST_BOWLER").contains("No legal balls"));
        bowl(WICKET,DOT,DOT,DOT,DOT,DOT);
        assertTrue(answer("BEST_BOWLER").contains("Dev (1 for 2 in 1.0 overs)"));
        bowl(WICKET,TWO,DOT,DOT,DOT,DOT);
        assertTrue(answer("BEST_BOWLER").contains("Anu (1 for 2 in 1.0 overs) and Dev"));
        bowl(WICKET,DOT,DOT);
        assertTrue(answer("BEST_BOWLER").startsWith("Best bowler in the first innings: Zoya"));
        bowl(WICKET);
        assertTrue(answer("BEST_BOWLER").contains("Zoya (2 for 0 in 0.4 overs)"));
    }

    @Test void outlookUsesLiveStateAndIsRepeatable() {
        for (String question : List.of("who is likely to win ??","Who will win this match?","Which team is winning?"))
            assertEquals("WIN_OUTLOOK",LocalQuestions.classify(question).path("intent").asText());
        assertNull(LocalQuestions.classify("Who will win tomorrow?"));
        var first = WinOutlook.estimate(state);
        assertEquals(first,WinOutlook.estimate(state));
        assertTrue(first.contains("2,000 simulations"));
        var values = java.util.regex.Pattern.compile("([0-9]+[.][0-9]+)%").matcher(first)
            .results().mapToDouble(m -> Double.parseDouble(m.group(1))).toArray();
        assertEquals(3,values.length);
        assertEquals(100.0,Arrays.stream(values).sum(),0.00001);
        bowl(SIX);
        for (int i=0;i<10;i++) bowl(WICKET);
        assertTrue(WinOutlook.estimate(state).startsWith("Delhi are favoured."));
        for (int i=0;i<119;i++) bowl(DOT);
        var last = WinOutlook.estimate(state);
        assertTrue(last.startsWith("Goa are favoured."));
        assertTrue(last.contains("19.5 overs"));
        assertTrue(last.contains("tie"));
    }

    @Test void chase() {
        bowl(FOUR);
        for (int i=0;i<10;i++) bowl(WICKET);
        assertEquals("Goa are 4/10.",format(new Request("SCORE",1,null),state,balls));
        balls.clear();
        assertEquals("Delhi are 0/0.",answer("SCORE"));
        assertEquals(UNKNOWN,answer("LATEST_DELIVERY"));
        bowl(TWO);
        assertEquals("The target is 5.",answer("TARGET"));
        assertEquals("Delhi need 3 to win.",answer("RUNS_REQUIRED"));
    }

    @Test void rejectsInjectedParameters() {
        var mapper = new ObjectMapper();
        var node = mapper.createObjectNode().put("intent","BATTER_RUNS").put("player","Asha");
        assertNotNull(validate(node,"Asha runs?",state));
        assertNull(validate(node,"Mira runs?",state));
        assertNull(validate(node.put("innings",2),"Asha runs?",state));
        assertNull(validate(node.put("innings","1"),"Asha runs?",state));
        assertNull(validate(node.put("innings",1).put("gameId",5),"Asha runs?",state));
        assertEquals(UNKNOWN,answer("WRITE_SCORE"));
    }
}
