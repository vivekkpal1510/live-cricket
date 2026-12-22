package app.cricket.chat;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class ChatLimit {
    private static final long WINDOW = 10_000;
    private final Map<String,ArrayDeque<Long>> attempts = new HashMap<>();
    private final Clock clock;

    ChatLimit(Clock clock) { this.clock = clock; }

    private void expire(ArrayDeque<Long> times, long now) {
        while (!times.isEmpty() && times.peekFirst() <= now - WINDOW) times.removeFirst();
    }

    // Returns zero when admitted, otherwise the time until the oldest attempt expires.
    synchronized long retryMillis(String userId) {
        long now = clock.millis();
        var times = attempts.computeIfAbsent(userId, ignored -> new ArrayDeque<>());
        expire(times,now);
        if (times.size() >= 5) return times.peekFirst() + WINDOW - now;
        times.addLast(now);
        return 0;
    }

    @Scheduled(fixedDelay=60_000)
    synchronized void cleanup() {
        long now = clock.millis();
        attempts.values().removeIf(times -> {
            expire(times,now);
            return times.isEmpty();
        });
    }
}
