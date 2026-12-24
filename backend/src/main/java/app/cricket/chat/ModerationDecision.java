package app.cricket.chat;

import java.time.Instant;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("moderationDecisions")
record ModerationDecision(String id, String decision, Instant checkedAt, Instant expiresAt) {
    boolean active(Instant now) {
        return expiresAt != null && expiresAt.isAfter(now);
    }
}
