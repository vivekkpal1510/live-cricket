package app.cricket.realtime;

import app.cricket.ai.InningsSummaries.Summary;
import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.Ball;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.Map;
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
    private Thread dispatcher;
    private final ChatQueue chat;
    private Thread chatDispatcher;
    private long dispatched;
    private boolean rankingDirty;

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

    private void broadcast(Ball ball) {
        if (ball.commentary()!=null) ball=ball.live(ball.updatedGameId(),ball.overClosed());
        for (Fan fan : fans.values()) {
            if (!fan.pending.offer(ball)) fan.disconnect();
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
        final ArrayBlockingQueue<Object> pending = new ArrayBlockingQueue<>(64);
        final Thread writer;
        long cursor;
        final java.util.LinkedHashSet<Long> shown = new java.util.LinkedHashSet<>();

        void summary(Summary summary) throws IOException {
            if (!shown.add(summary.lastSeq())) return;
            if (shown.size()>32) shown.removeFirst();
            socket.sendMessage(new TextMessage(json.writeValueAsString(summary)));
        }

        Fan(WebSocketSession socket, long since) {
            this.socket = socket;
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
                    Object item = pending.take();
                    if (item instanceof Summary finished) {
                        summary(finished);
                        continue;
                    }
                    if (item instanceof TextMessage frame) {
                        socket.sendMessage(frame);
                        continue;
                    }
                    Ball next = (Ball) item;
                    if (next.seq() <= cursor) continue;
                    Replay.range(engine, cursor, next.seq() - 1, this::send);
                    send(next);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                disconnect();
            }
        }

        void send(Ball ball) throws IOException {
            if (Thread.currentThread().isInterrupted() || !socket.isOpen()) throw new IOException("Closed");
            socket.sendMessage(new TextMessage(json.writeValueAsString(ball)));
            cursor = ball.seq();
            if (ball.updatedGameId() != null) {
                socket.sendMessage(new TextMessage(json.writeValueAsString(Map.of(
                    "type", "match_updated", "matchId", ball.matchId(),
                    "gameId", ball.updatedGameId(), "lastSeq", cursor))));
            }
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
