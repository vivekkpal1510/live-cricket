package app.cricket.realtime;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.web.bind.annotation.*;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RestController
class SocketDashboard {
    @Document("socketMetrics")
    record Sample(String id, Instant sampledAt, LiveHub.Metrics metrics) {}

    private final LiveHub hub;
    private final MongoTemplate db;
    private final String id;
    private final ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();

    SocketDashboard(LiveHub hub, MongoTemplate db, @Value("${HUB_ONLY:false}") boolean secondary) {
        this.hub = hub;
        this.db = db;
        this.id = secondary ? "Relay" : "Primary";
    }

    // Both profiles publish one aggregate each. Never block simulation or socket threads on storage.
    @PostConstruct
    void start() {
        sampler.scheduleWithFixedDelay(() -> {
            try {
                db.save(new Sample(id, Instant.now(), hub.sample()));
            } catch (RuntimeException ex) {
                LoggerFactory.getLogger(SocketDashboard.class).warn("Socket metrics temporarily unavailable",ex);
            }
        },0,5,TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() { sampler.shutdownNow(); }

    @GetMapping("/api/admin/sockets")
    List<Sample> samples() {
        return db.find(query(where("sampledAt").gt(Instant.now().minusSeconds(15)))
            .with(org.springframework.data.domain.Sort.by("_id")),Sample.class);
    }
}
