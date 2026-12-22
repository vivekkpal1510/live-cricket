package app.cricket.simulator;

import static org.junit.jupiter.api.Assertions.*;
import app.cricket.match.Scoring.Outcome;
import java.util.EnumSet;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SimulatorTest {
    @Test
    void reproducibleGeneratorCoversEveryAllowedOutcome() {
        var first = new Random(42);
        var second = new Random(42);
        var seen = EnumSet.noneOf(Outcome.class);
        for (int i = 0; i < 2000; i++) {
            var outcome = Simulator.choose(first);
            assertEquals(outcome, Simulator.choose(second));
            seen.add(outcome);
        }
        assertEquals(EnumSet.allOf(Outcome.class), seen);
    }
}
