package app.cricket.chat;

import app.cricket.ai.Provider;
import app.cricket.realtime.ChatQueue;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Instant;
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
    }

    ChatMessage post(String userId, String text) throws InterruptedException {
        var decision = provider.moderate(text);
        if (decision == Provider.Decision.BLOCK) throw new Blocked();
        if (decision != Provider.Decision.ALLOW) throw new Provider.Unavailable();
        var user = db.findById(userId, org.bson.Document.class,"users");
        if (user == null) throw new IllegalStateException("Missing account");
        return append(userId,user.getString("name"),text);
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
