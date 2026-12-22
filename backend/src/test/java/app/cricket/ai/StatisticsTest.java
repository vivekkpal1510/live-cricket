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
