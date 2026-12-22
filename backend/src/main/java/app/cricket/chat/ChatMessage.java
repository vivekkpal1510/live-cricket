package app.cricket.chat;

import java.time.Instant;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("chat")
public record ChatMessage(String id, String matchId, String userId, String name,
                          String text, Instant createdAt) {}
