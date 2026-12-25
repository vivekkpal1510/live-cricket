package app.cricket.chat;

import java.time.Instant;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("moderationDecisions")
record ModerationDecision(String id, String decision, Instant checkedAt, Instant expiresAt) {
    boolean active(Instant now) {
        return checkedAt != null && !checkedAt.isAfter(now) && expiresAt != null &&
            expiresAt.isAfter(now) && !expiresAt.isAfter(checkedAt.plusSeconds(86400));
    }
}
