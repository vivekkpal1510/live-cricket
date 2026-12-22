package app.cricket.match;

import static app.cricket.match.Scoring.*;
import static app.cricket.match.Scoring.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ScoringTest {
    private State state = demo();

    private Delivery play(Outcome outcome) {
        Delivery delivery = apply(state, outcome, Instant.EPOCH.plusMillis(state.lastSeq() * 2500));
        state = delivery.state();
        return delivery;
    }

    private void repeat(int count, Outcome outcome) {
        for (int i = 0; i < count; i++) play(outcome);
    }

    @Test
    void extrasRepeatSlotAndLockWindowBeforeAnyLegalBall() {
        assertEquals(new Window(1, 1), state.snapshot().nextPrediction());
        Ball wide = play(WIDE).ball();
        assertEquals(0, wide.runs());
        assertEquals(1, wide.extras());
        assertEquals(0, wide.runRate());
        assertFalse(wide.isLegal());
        assertEquals(new Window(1, 2), state.snapshot().nextPrediction());
        Ball noBall = play(NO_BALL).ball();
        assertEquals(2, noBall.seq());
        assertEquals(1, noBall.ball());
        assertFalse(noBall.isLegal());
        assertEquals("no-ball", noBall.extraType());
        assertEquals(0, noBall.runs());
        assertEquals(2, noBall.totalRuns());
        assertEquals(0, noBall.legalBalls());
        Ball first = play(FOUR).ball();
        assertEquals(wide.strikerId(), first.strikerId());
        assertEquals(1, first.ball());
        assertEquals(3, first.seq());
        repeat(4, DOT);
        Over over = play(SIX).over();
        assertTrue(over.closed());
        assertEquals(12, over.runs());
        assertEquals("pending", over.settlementStatus());
        assertEquals(new Window(1, 2), state.snapshot().nextPrediction());
        Ball next = play(WIDE).ball();
        assertEquals(2, next.over());
        assertEquals(1, next.ball());
        assertEquals(1, state.overRuns());
        assertEquals(new Window(1, 3), state.snapshot().nextPrediction());
    }

    @Test
    void strikeChangesOnOddRunsDismissalsAndOverBoundaries() {
        assertEquals("p1", play(SINGLE).ball().strikerId());
        assertEquals("p2", play(TWO).ball().strikerId());
        assertEquals("p2", play(THREE).ball().strikerId());
        Ball wicket = play(WICKET).ball();
        assertTrue(wicket.isLegal());
        assertTrue(wicket.isWicket());
        assertEquals("p1", wicket.strikerId());
        assertEquals(1, wicket.totalWickets());
        assertEquals("p3", play(FOUR).ball().strikerId());
        Ball sixth = play(SINGLE).ball();
        Ball seventh = play(DOT).ball();
        assertEquals(sixth.strikerId(), seventh.strikerId());
        assertNotEquals(sixth.bowlerId(), seventh.bowlerId());
        repeat(4, DOT);
        play(WICKET);
        assertEquals("p2", play(SINGLE).ball().strikerId());
        assertEquals("p4", play(DOT).ball().strikerId());
    }

    @Test
    void runRateUsesLegalBallsWithoutRounding() {
        repeat(4, SIX);
        repeat(11, DOT);
        assertEquals(24, state.runs());
        assertEquals(15, state.legalBalls());
        assertEquals("2.3", state.snapshot().overs());
        assertEquals(9.60, state.snapshot().runRate());
        repeat(2, DOT);
        assertEquals(144.0 / 17, state.snapshot().runRate());
    }

    @Test
    void fullInningsTieAndRollover() {
        repeat(115, DOT);
        assertNull(state.snapshot().nextPrediction());
        repeat(4, DOT);
        Ball last = play(FOUR).ball();
        assertEquals("20.0", last.overs());
        assertEquals(20, last.over());
        assertEquals(6, last.ball());
        assertEquals(5, state.target());
        assertEquals(2, state.innings());
        assertEquals(new Window(2, 1), state.snapshot().nextPrediction());
        assertEquals("Delhi", state.snapshot().battingTeam());
        play(FOUR);
        repeat(119, DOT);
        assertEquals(new Result(1, 4, 4, "tie", 240), state.lastResult());
        assertEquals(2, state.gameId());
        assertEquals("Goa", state.snapshot().battingTeam());
        assertNull(state.target());
        assertEquals(0, state.runs());
        assertEquals(241, play(SIX).ball().seq());
    }

    @Test
    void allOutAndDefendedTargetClosePartialOvers() {
        play(SIX);
        repeat(9, WICKET);
        Delivery last = play(WICKET);
        assertEquals(10, last.ball().totalWickets());
        assertTrue(last.over().closed());
        assertEquals(7, state.target());
        repeat(10, WICKET);
        assertEquals(new Result(1, 6, 0, "Goa", 21), state.lastResult());
    }

    @Test
    void chaseCanFinishOnExtraOrBoundary() {
        repeat(10, WICKET);
        Delivery win = play(WIDE);
        assertTrue(win.over().closed());
        assertEquals(state.lastResult(), win.over().result());
        assertEquals(0, win.ball().legalBalls());
        assertEquals(1, win.over().runs());
        assertEquals(new Result(1, 0, 1, "Delhi", 11), state.lastResult());
        play(FOUR);
        repeat(10, WICKET);
        assertEquals(5, state.target());
        Delivery second = play(SIX);
        assertEquals(2, second.ball().gameId());
        assertEquals(3, state.gameId());
        assertEquals(new Result(2, 4, 6, "Delhi", 23), state.lastResult());
    }
}
