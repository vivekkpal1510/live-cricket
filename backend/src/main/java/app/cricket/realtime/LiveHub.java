package app.cricket.realtime;

import app.cricket.ai.InningsSummaries.Summary;
import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.Ball;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class LiveHub extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(LiveHub.class);
    private final MatchEngine engine;
    private final BallQueue queue;
    private final ObjectMapper json;
    private final Map<String, Fan> fans = new ConcurrentHashMap<>();
    private java.util.LongSummaryStatistics delay = new java.util.LongSummaryStatistics();

    record Metrics(int sockets, int queued, long sends, double meanMs, long maxMs) {}

    Metrics sample() {
        int queued = fans.values().stream().mapToInt(f -> f.pending.size()).sum();
        synchronized (this) {
            var metrics = new Metrics(fans.size(),queued,delay.getCount(),delay.getAverage(),
                Math.max(0,delay.getMax()));
            delay = new java.util.LongSummaryStatistics();
            return metrics;
        }
    }

    private synchronized void sent(long occurred) {
        delay.accept(Math.max(0,System.currentTimeMillis()-occurred));
    }

    private Thread dispatcher;
    private final ChatQueue chat;
    private Thread chatDispatcher;
    private long dispatched;
    private boolean rankingDirty;

    @org.springframework.beans.factory.annotation.Value("${WS_DELIVERY_PROBES:true}")
    boolean deliveryProbes;

    LiveHub(MatchEngine engine, BallQueue queue, ObjectMapper json, ChatQueue chat) {
        this.chat = chat;
        this.engine = engine;
        this.queue = queue;
        this.json = json;
    }

    @PostConstruct
    void start() {
        dispatched = engine.current().lastSeq();
        if (queue.relay!=null) queue.relay.start(queue,chat);
        chatDispatcher = Thread.ofVirtual().name("demo-q2").start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    var message = chat.take();
                    var frame = new TextMessage(json.writeValueAsString(Map.of(
                        "type","chat", "matchId",message.matchId(), "message",message)));
                    for (Fan fan : fans.values()) {
                        // Reserve the last 16 slots for match events. Reconnecting reloads history.
                        if (fan.pending.remainingCapacity() <= 16 || !fan.pending.offer(frame))
                            fan.disconnect();
                    }
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    log.error("Chat dispatch failed");
                    fans.values().forEach(Fan::disconnect);
                }
            }
        });
        dispatcher = Thread.ofVirtual().name("demo-q1").start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    dispatch(queue.poll());
                    while (queue.summaries.peek()!=null && queue.summaries.peek().lastSeq()<=dispatched) {
                        var summary=queue.summaries.remove();
                        for (Fan fan:fans.values()) if (!fan.pending.offer(summary)) fan.disconnect();
                    }
                    for (int i=0; i<16; i++) {
                        var line = queue.lines.peek();
                        if (line == null || line.ballSeq() > dispatched) break;
                        var frame = new TextMessage(json.writeValueAsString(line));
                        queue.lines.remove();
                        for (Fan fan : fans.values()) {
                            if (!fan.pending.offer(frame)) fan.disconnect();
                        }
                    }
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    log.error("Dispatch failed after sequence {}", dispatched, failure);
                }
            }
        });
    }

    // Only the Q1 reader advances this cursor. A timed-out poll also repairs a lost final event.
    void dispatch(Ball next) throws IOException {
        long through = next == null ? engine.current().lastSeq() : next.seq() - 1;
        Replay.range(engine, dispatched, through, this::broadcast);
        if (next != null && next.seq() > dispatched) broadcast(next);
        // Refresh from durable scores even when the original ball notification was lost.
        if (rankingDirty) {
            if (!fans.isEmpty()) {
                var ranking = engine.ranking();
                var frame = new TextMessage(json.writeValueAsString(Map.of(
                    "type","leaderboard", "matchId","demo", "gameId",ranking.gameId(),
                    "leaderboard",ranking.leaderboard())));
                for (Fan fan : fans.values()) {
                    if (!fan.pending.offer(frame)) fan.disconnect();
                }
            }
            rankingDirty = false;
        }
    }

    // A ball and its optional transition are identical for every recipient.
    // Both TextMessages have immutable String payloads, shared by all writers.
    private record Frames(long seq, long occurred, TextMessage ball, TextMessage transition) {}
    private record Delivery(Frames frames, long dueNanos) {}

    private Frames encode(Ball ball) throws IOException {
        var frame = new TextMessage(json.writeValueAsString(ball));
        var transition = ball.updatedGameId()==null ? null :
            new TextMessage(json.writeValueAsString(Map.of("type","match_updated",
                "matchId",ball.matchId(),"gameId",ball.updatedGameId(),"lastSeq",ball.seq())));
        return new Frames(ball.seq(),ball.occurredAt().toEpochMilli(),frame,transition);
    }

    // Avoid a burst of simultaneous TCP writes into one shared downstream link.
    // The first socket per address gets no delay. Deadlines are absolute, so
    // a busy writer never accumulates a delay per queued ball or during replay.
    static long spacingNanos(int index, int size) {
        if (size<=1) return 0;
        return Math.min(TimeUnit.MILLISECONDS.toNanos(1L)*index,
            TimeUnit.MILLISECONDS.toNanos(24L)*index/(size-1));
    }

    private void broadcast(Ball ball) throws IOException {
        if (ball.commentary()!=null) ball=ball.live(ball.updatedGameId(),ball.overClosed());
        if (!fans.isEmpty()) {
            Frames frames = encode(ball);
            long start = System.nanoTime();
            var groups = new HashMap<String,ArrayList<Fan>>();
            for (Fan fan : fans.values())
                groups.computeIfAbsent(fan.peer,ignored -> new ArrayList<>(1)).add(fan);
            for (var group : groups.values()) {
                for (int i=0;i<group.size();i++) {
                    Fan fan = group.get(i);
                    var delivery = new Delivery(frames,start+spacingNanos(i,group.size()));
                    if (!fan.pending.offer(delivery)) fan.disconnect();
                }
            }
        }
        dispatched = ball.seq();
        if (Boolean.TRUE.equals(ball.overClosed())) rankingDirty = true;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) {
        Fan fan = new Fan(socket, (long) socket.getAttributes().get("since"));
        fans.put(socket.getId(), fan);
        fan.writer.start();
    }

    @Override
    protected void handlePongMessage(WebSocketSession socket, PongMessage pong) {
        Fan fan = fans.get(socket.getId());
        ByteBuffer payload = pong.getPayload().asReadOnlyBuffer();
        if (fan!=null && payload.remaining()==Long.BYTES) {
            long seq = payload.getLong();
            if (seq==fan.probing) fan.acknowledged=seq;
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        Fan fan = fans.remove(socket.getId());
        if (fan != null) fan.writer.interrupt();
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable failure) {
        Fan fan = fans.get(socket.getId());
        if (fan != null) fan.disconnect();
    }

    @PreDestroy
    void stop() {
        if (dispatcher != null) dispatcher.interrupt();
        if (chatDispatcher != null) chatDispatcher.interrupt();
        fans.values().forEach(Fan::disconnect);
    }

    private final class Fan {
        final WebSocketSession socket;
        final String peer;
        final ArrayBlockingQueue<Object> pending = new ArrayBlockingQueue<>(64);
        final Thread writer;
        long cursor;
        volatile long probing, acknowledged;
        long sentAt;
        int probes;

        // A sparse stream can leave a lost TCP segment waiting for a full timeout.
        // Send small control frames so a receiver can signal gaps. The same writer
        // handles all frames, prioritizes queued data and stops after the first pong.
        Object nextItem() throws InterruptedException, IOException {
            while (probing!=0 && acknowledged!=probing && probes<3) {
                long due = sentAt+TimeUnit.MILLISECONDS.toNanos(50L+75L*probes);
                Object item = pending.poll(Math.max(0,due-System.nanoTime()),TimeUnit.NANOSECONDS);
                if (item!=null) return item;
                if (acknowledged==probing) break;
                if (System.nanoTime()-sentAt>TimeUnit.MILLISECONDS.toNanos(300)) break;
                socket.sendMessage(new PingMessage(ByteBuffer.allocate(Long.BYTES).putLong(probing).flip()));
                probes++;
            }
            return pending.take();
        }
        final java.util.LinkedHashSet<Long> shown = new java.util.LinkedHashSet<>();

        void summary(Summary summary) throws IOException {
            if (!shown.add(summary.lastSeq())) return;
            if (shown.size()>32) shown.removeFirst();
            socket.sendMessage(new TextMessage(json.writeValueAsString(summary)));
        }

        Fan(WebSocketSession socket, long since) {
            this.socket = socket;
            peer = (String) socket.getAttributes().getOrDefault("peer",socket.getId());
            this.cursor = since;
            writer = Thread.ofVirtual().name("fan-" + socket.getId()).unstarted(this::write);
        }

        void write() {
            try {
                // Registration precedes the watermark. One FIFO buffers live balls during
                // replay and stays in use afterwards, so there is no queue handoff race.
                Replay.range(engine, cursor, engine.current().lastSeq(), this::send);
                for (var recent:engine.recentSummaries(cursor)) summary(recent);
                while (!Thread.currentThread().isInterrupted()) {
                    Object item = nextItem();
                    if (item instanceof Summary finished) {
                        summary(finished);
                        continue;
                    }
                    if (item instanceof TextMessage frame) {
                        socket.sendMessage(frame);
                        continue;
                    }
                    Delivery next = (Delivery) item;
                    Frames frames = next.frames();
                    if (frames.seq() <= cursor) continue;
                    Replay.range(engine, cursor, frames.seq() - 1, this::send);
                    long wait = next.dueNanos()-System.nanoTime();
                    if (wait>0) TimeUnit.NANOSECONDS.sleep(wait);
                    send(frames);
                    sent(frames.occurred());
                    if (deliveryProbes) {
                        probing = cursor;
                        probes = 0;
                        sentAt = System.nanoTime();
                    }
                    long lateMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-next.dueNanos());
                    if (lateMs>=250) log.warn("Slow WebSocket writer seq={} overdueMs={}",cursor,lateMs);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                disconnect();
            }
        }

        void send(Ball ball) throws IOException {
            send(encode(ball));
        }

        void send(Frames frames) throws IOException {
            if (Thread.currentThread().isInterrupted() || !socket.isOpen()) throw new IOException("Closed");
            socket.sendMessage(frames.ball());
            cursor = frames.seq();
            if (frames.transition()!=null) socket.sendMessage(frames.transition());
        }

        void disconnect() {
            if (!fans.remove(socket.getId(), this)) return;
            writer.interrupt();
            Thread.startVirtualThread(() -> {
                try {
                    socket.close(new CloseStatus(1013, "Reconnect and replay"));
                } catch (IOException ignored) {
                    // Transport already closed.
                }
            });
        }
    }
}
