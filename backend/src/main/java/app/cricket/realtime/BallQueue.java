package app.cricket.realtime;

import app.cricket.ai.InningsSummaries.Summary;
import app.cricket.match.Scoring.Ball;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class BallQueue {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    RedisRelay relay;

    // Reserve delivery capacity independently of late commentary.
    public record Line(String type, String matchId, long gameId, long ballSeq, String text) {}
    final ArrayBlockingQueue<Line> lines = new ArrayBlockingQueue<>(256);

    final ArrayBlockingQueue<Summary> summaries = new ArrayBlockingQueue<>(32);

    public void publish(Summary summary) throws InterruptedException {
        if (relay!=null) relay.publish(summary);
        else summaries.put(summary);
    }

    public void publish(Line line) throws InterruptedException {
        if (relay!=null) relay.publish(line);
        else lines.put(line);
    }

    private final ArrayBlockingQueue<Ball> pending = new ArrayBlockingQueue<>(256);

    public void publish(Ball ball) {
        if (relay!=null) relay.publish(ball);
        else accept(ball);
    }

    void accept(Ball ball) {
        pending.offer(ball);
    }

    Ball poll() throws InterruptedException {
        return pending.poll(250, TimeUnit.MILLISECONDS);
    }
}
