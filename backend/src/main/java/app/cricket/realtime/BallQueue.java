package app.cricket.realtime;

import app.cricket.match.Scoring.Ball;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class BallQueue {
    // Reserve delivery capacity independently of late commentary.
    public record Line(String type, String matchId, long gameId, long ballSeq, String text) {}
    final ArrayBlockingQueue<Line> lines = new ArrayBlockingQueue<>(256);

    public void publish(Line line) throws InterruptedException {
        lines.put(line);
    }

    private final ArrayBlockingQueue<Ball> pending = new ArrayBlockingQueue<>(256);

    public void publish(Ball ball) {
        pending.offer(ball);
    }

    Ball poll() throws InterruptedException {
        return pending.poll(250, TimeUnit.MILLISECONDS);
    }
}
