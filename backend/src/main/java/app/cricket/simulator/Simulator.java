package app.cricket.simulator;

import static app.cricket.match.Scoring.Outcome.*;
import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.Outcome;
import app.cricket.match.Scoring.Ball;
import java.time.Duration;
import java.time.Instant;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Simulator {
    private static final Logger log = LoggerFactory.getLogger(Simulator.class);
    private final MatchEngine engine;
    private final RandomGenerator random;
    private Instant previous;

    Simulator(MatchEngine engine, RandomGenerator random) {
        this.engine = engine;
        this.random = random;
    }

    public static Outcome choose(RandomGenerator random) {
        int roll = random.nextInt(100);
        if (roll < 30) return DOT;
        if (roll < 62) return SINGLE;
        if (roll < 75) return TWO;
        if (roll < 77) return THREE;
        if (roll < 87) return FOUR;
        if (roll < 92) return SIX;
        if (roll < 96) return WICKET;
        if (roll < 99) return WIDE;
        return NO_BALL;
    }

    public Ball advance() {
        return engine.advance(choose(random)).ball();
    }

    @Scheduled(fixedRateString = "${SIM_INTERVAL_MS:2500}", initialDelayString = "${SIM_INTERVAL_MS:2500}")
    void tick() {
        var ball = advance();
        if (previous != null) {
            long gap = Duration.between(previous, ball.occurredAt()).toMillis();
            if (gap > 3000) log.warn("Delivery {} gap {} ms exceeds 3000 ms", ball.seq(), gap);
        }
        previous = ball.occurredAt();
    }
}
