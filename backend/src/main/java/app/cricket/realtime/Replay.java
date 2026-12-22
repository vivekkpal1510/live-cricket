package app.cricket.realtime;

import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.Ball;
import java.io.IOException;

final class Replay {
    private Replay() {}

    interface Sink {
        void send(Ball ball) throws IOException;
    }

    static void range(MatchEngine engine, long cursor, long through, Sink sink) throws IOException {
        while (cursor < through) {
            long end = cursor + Math.min(128, through - cursor);
            for (Ball ball : engine.history(cursor, end)) {
                if (ball.seq() != cursor + 1) throw new IOException("Non-contiguous history");
                sink.send(ball);
                cursor = ball.seq();
            }
            if (cursor != end) throw new IOException("Incomplete history");
        }
    }
}
