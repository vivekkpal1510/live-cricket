package app.cricket.chat;

import app.cricket.ai.Provider;
import app.cricket.realtime.ChatQueue;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

@Service
class ChatService {
    static final class Blocked extends RuntimeException {}
    private static final Duration MODERATION_CACHE_TTL = Duration.ofHours(24);
    private final MongoTemplate db;
    private final ChatQueue queue;
    private final Clock clock;
    private final Provider provider;

    ChatService(MongoTemplate db, ChatQueue queue, Clock clock, Provider provider) {
        this.db = db;
        this.queue = queue;
        this.clock = clock;
        this.provider = provider;
    }

    @org.springframework.beans.factory.annotation.Value("${HUB_ONLY:false}")
    private boolean hubOnly;

    @PostConstruct
    void initialize() {
        if (hubOnly) return;
        db.indexOps(ChatMessage.class).createIndex(new Index().on("matchId", Sort.Direction.ASC)
            .on("createdAt",Sort.Direction.ASC).on("_id",Sort.Direction.ASC));
        db.indexOps(ModerationDecision.class).createIndex(
            new Index().on("expiresAt", Sort.Direction.ASC).expire(0));
    }

    ChatMessage post(String userId, String text) throws InterruptedException {
        var decision = moderate(text);
        if (decision == Provider.Decision.BLOCK) throw new Blocked();
        if (decision != Provider.Decision.ALLOW) throw new Provider.Unavailable();
        var user = db.findById(userId, org.bson.Document.class,"users");
        if (user == null) throw new IllegalStateException("Missing account");
        return append(userId,user.getString("name"),text);
    }

    private Provider.Decision moderate(String text) {
        if (ModerationRules.definitelyBlocked(text)) return Provider.Decision.BLOCK;

        Instant now = Instant.ofEpochMilli(clock.millis());
        String id = digest(ModerationRules.normalize(text));
        var cached = db.findById(id, ModerationDecision.class);
        if (cached != null && cached.active(now)) {
            if ("BLOCK".equals(cached.decision())) return Provider.Decision.BLOCK;
            if ("ALLOW".equals(cached.decision())) return Provider.Decision.ALLOW;
            // An unknown decision must go through fresh moderation.
        }

        var decision = provider.moderate(text);
        if (decision == Provider.Decision.ALLOW || decision == Provider.Decision.BLOCK) {
            db.save(new ModerationDecision(id, decision.name(), now, now.plus(MODERATION_CACHE_TTL)));
        }
        return decision;
    }

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required", impossible);
        }
    }

    long moderationRetrySeconds() {
        return provider.cooldownSeconds();
    }

    // Serialize approved writes and notifications independently of match deliveries.
    private synchronized ChatMessage append(String userId, String name, String text) throws InterruptedException {
        var message = new ChatMessage(new ObjectId().toHexString(),"demo",userId,name,text,
            Instant.ofEpochMilli(clock.millis()));
        db.insert(message);
        queue.publish(message);
        return message;
    }

    List<ChatMessage> recent(int limit) {
        var query = Query.query(Criteria.where("matchId").is("demo"))
            .with(Sort.by(Sort.Direction.DESC,"createdAt","_id")).limit(Math.min(100,limit));
        return db.find(query,ChatMessage.class).reversed();
    }
}
