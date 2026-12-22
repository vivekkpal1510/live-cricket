package app.cricket.ai;

import static app.cricket.match.Scoring.*;
import static app.cricket.match.Scoring.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class InningsSummariesTest {
    @Test void verifiesTotalsTiesExtrasAndEveryPhrase() {
        State state=demo();
        List<Ball> rows=new ArrayList<>();
        for (var result:List.of(WIDE,FOUR,SINGLE,NO_BALL,FOUR,SINGLE)) {
            var d=apply(state,result,Instant.EPOCH);
            state=d.state();
            rows.add(d.ball());
        }
        var options=InningsSummaries.choices("Goa",rows);
        var lines=options.stream().map(List::getFirst).toList();
        assertEquals(List.of("Goa finished on 12/0 in 0.4 overs.","Top score of 5 by Asha and Mira.",
            "Fours 2 · Sixes 0 · Extras 2"),lines);
        assertTrue(InningsSummaries.valid(options,lines));
        assertTrue(InningsSummaries.valid(options,options.stream().map(List::getLast).toList()));
        assertFalse(InningsSummaries.valid(options,lines.reversed()));
        assertFalse(InningsSummaries.valid(options,lines.subList(0,2)));
        assertFalse(InningsSummaries.valid(options,List.of(lines.getFirst(),"Invented 999",lines.getLast())));
    }
}
