package app.cricket.realtime;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import app.cricket.ai.InningsSummaries.Summary;
import app.cricket.chat.ChatMessage;
import app.cricket.match.Scoring.Ball;
import app.cricket.realtime.BallQueue.Line;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.*;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.pubsub.*;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.*;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/** One writer numbers committed events. Redis delivers them, Mongo repairs missed notifications. */
@Component
@ConditionalOnProperty(name="CRICKET_REDIS")
class RedisRelay {
    private static final String CHANNEL="cricket:demo:events";
    private static final org.slf4j.Logger log=LoggerFactory.getLogger(RedisRelay.class);
    @Document("hubEvents")
    record Event(long id,Instant createdAt,Ball ball,Line line,ChatMessage chat,Summary summary,
                 Long updatedGameId,Boolean overClosed) {}

    private final MongoTemplate db;
    private final ObjectMapper json;
    private final RedisClient redis;
    private StatefulRedisConnection<String,String> publisher;
    private StatefulRedisPubSubConnection<String,String> subscription;
    private final ArrayBlockingQueue<String> incoming=new ArrayBlockingQueue<>(512);
    private long serial;
    private long cursor;
    private Thread reader;

    RedisRelay(MongoTemplate db,ObjectMapper json,@Value("${CRICKET_REDIS}") String url) {
        this.db=db;
        this.json=json;
        redis=RedisClient.create(url);
        redis.setOptions(ClientOptions.builder().disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
            .requestQueueSize(512).build());
    }

    @PostConstruct void connect() {
        db.indexOps(Event.class).createIndex(new Index().on("createdAt",Sort.Direction.ASC).expire(Duration.ofHours(24)));
        var latest=db.findOne(new Query().with(Sort.by(Sort.Direction.DESC,"_id")),Event.class);
        cursor=serial=latest==null?0:latest.id();
        publisher=redis.connect();
        subscription=redis.connectPubSub();
        subscription.addListener(new RedisPubSubAdapter<>() {
            @Override public void message(String channel,String payload) {
                incoming.offer(payload); // A full buffer is repaired by the next reconciliation.
            }
        });
        subscription.sync().subscribe(CHANNEL);
    }

    synchronized void publish(Object item) {
        Ball ball=item instanceof Ball b?b:null;
        var event=new Event(++serial,Instant.now(),ball,item instanceof Line l?l:null,
            item instanceof ChatMessage c?c:null,item instanceof Summary s?s:null,
            ball==null?null:ball.updatedGameId(),ball==null?null:ball.overClosed());
        try {
            db.insert(event);
            if (publisher.isOpen()) publisher.async().publish(CHANNEL,json.writeValueAsString(event));
        } catch (Exception failure) {
            log.warn("Relay publish failed for event {}. Reconcile from storage",serial);
        }
    }

    void start(BallQueue balls,ChatQueue chats) {
        reader=Thread.ofVirtual().name("redis-reconciliation").start(()->{
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    String payload=incoming.poll(250,TimeUnit.MILLISECONDS);
                    Event event=payload==null?null:json.readValue(payload,Event.class);
                    if (event!=null && event.id()<=cursor) continue;
                    if (event!=null && event.id()==cursor+1) {
                        deliver(event,balls,chats);
                    } else {
                        for (var missed:db.find(query(where("_id").gt(cursor))
                                .with(Sort.by("_id")).limit(128),Event.class)) deliver(missed,balls,chats);
                    }
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    log.warn("Will retry relay reconciliation after event {}",cursor,failure);
                }
            }
        });
    }

    private void deliver(Event e,BallQueue balls,ChatQueue chats) throws InterruptedException {
        if (e.ball()!=null) {
            // Private transition flags are omitted from the public Ball JSON.
            balls.accept(e.ball().live(e.updatedGameId(),e.overClosed()));
        } else if (e.chat()!=null) chats.accept(e.chat());
        else if (e.line()!=null) balls.lines.put(e.line());
        else if (e.summary()!=null) balls.summaries.put(e.summary());
        cursor=e.id();
    }

    @PreDestroy void stop() {
        if (reader!=null) reader.interrupt();
        if (subscription!=null) subscription.close();
        if (publisher!=null) publisher.close();
        redis.shutdown();
    }
}
