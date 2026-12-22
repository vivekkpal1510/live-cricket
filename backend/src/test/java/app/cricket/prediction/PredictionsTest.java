package app.cricket.prediction;

import static app.cricket.match.Scoring.*;
import static app.cricket.prediction.Predictions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PredictionsTest {
    @Test void canonicalBucketsAndBoundaryAwards() {
        assertEquals("0-5",canonical("0–5"));
        assertEquals("6-10",canonical("6–10"));
        for (String invalid : List.of("0—5","6 - 10"," 11+","10+","11","")) {
            assertThrows(IllegalArgumentException.class, () -> canonical(invalid));
        }
        int[] totals = {0,5,6,10,11,36};
        int[][] awards = {{10,10,3,3,0,0},{3,3,10,10,3,3},{0,0,3,3,10,10}};
        String[] buckets = {"0-5","6-10","11+"};
        for (int i=0;i<3;i++) for (int j=0;j<totals.length;j++)
            assertEquals(awards[i][j],points(buckets[i],totals[j]));
    }

    @Test void wideLocksTheWindowEvenBeforeTheFirstLegalBall() {
        var before = demo();
        assertEquals(new Window(1,1),before.snapshot().nextPrediction());
        var after = apply(before,Outcome.WIDE,Instant.EPOCH).state();
        var service = new Predictions(null,null);
        assertThrows(Locked.class,()->service.insert(after,"u",new Window(1,1),"11+"));
        assertThrows(Locked.class,()->service.insert(after,"u",new Window(1,3),"11+"));
        assertEquals(new Window(1,2),after.snapshot().nextPrediction());
    }

    private Prediction row(String id,int innings,String status,Integer points) {
        return new Prediction(id+innings,"demo",1,id,innings,1,"6-10",status,points,Instant.EPOCH,id);
    }

    @Test void bothInningsCountOnceWithStableTiesAndReset() {
        var rows = List.of(row("b",1,"scored",3),row("b",2,"scored",10),
            row("a",1,"scored",10),row("a",2,"scored",3),row("c",1,"scored",0),
            row("d",1,"pending",null),row("e",1,"void",null));
        assertEquals(List.of(new Rank(1,"a","a",13),new Rank(2,"b","b",13),
            new Rank(3,"c","c",0)),rank(1,rows).leaderboard());
        assertTrue(rank(2,rows).leaderboard().isEmpty());
    }
}
