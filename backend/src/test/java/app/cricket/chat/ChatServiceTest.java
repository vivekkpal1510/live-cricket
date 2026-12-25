package app.cricket.chat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import app.cricket.ai.Provider;
import app.cricket.realtime.ChatQueue;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class ChatServiceTest {
    @Test void invalidOrExpiredApprovalRequiresFreshModeration() {
        var db=mock(MongoTemplate.class);
        var provider=mock(Provider.class);
        var queue=mock(ChatQueue.class);
        var now=Instant.EPOCH;
        var service=new ChatService(db,queue,Clock.fixed(now,ZoneOffset.UTC),provider);
        when(provider.moderate("message")).thenThrow(new Provider.Unavailable());
        for(var entry:java.util.List.of(
            new ModerationDecision("key",null,now,now.plusSeconds(30)),
            new ModerationDecision("key","UNKNOWN",now,now.plusSeconds(30)),
            new ModerationDecision("key","ALLOW",now.minusSeconds(1),now),
            new ModerationDecision("key","ALLOW",now,now.plusSeconds(86401)),
            new ModerationDecision("key","ALLOW",null,now.plusSeconds(30)))) {
            when(db.findById(anyString(),eq(ModerationDecision.class))).thenReturn(entry);
            assertThrows(Provider.Unavailable.class,()->service.post("fan","message"));
        }
        verify(provider,times(5)).moderate("message");
        verify(db,never()).insert(any(ChatMessage.class));
        verifyNoInteractions(queue);
    }

    @Test void cachedDecisionAvoidsASecondProviderCall() throws Exception {
        var db = mock(MongoTemplate.class);
        var queue = mock(ChatQueue.class);
        var provider = mock(Provider.class);
        var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        when(provider.moderate("Great   over!")).thenReturn(Provider.Decision.ALLOW);
        when(db.findById(any(String.class), eq(ModerationDecision.class))).thenReturn(null);
        when(db.findById("fan", Document.class, "users"))
            .thenReturn(new Document("name", "Fan"));
        when(db.insert(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(db.save(any(ModerationDecision.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var service = new ChatService(db, queue, clock, provider);

        service.post("fan", "Great   over!");
        var cached = new ModerationDecision("cached", "ALLOW", clock.instant(), clock.instant().plusSeconds(60));
        when(db.findById(any(String.class), eq(ModerationDecision.class))).thenReturn(cached);
        service.post("fan", "Great   over!");

        verify(provider, times(1)).moderate("Great   over!");
        verify(db, times(1)).save(any(ModerationDecision.class));
    }

    @Test void deterministicThreatIsBlockedWithoutCallingTheProvider() {
        var db = mock(MongoTemplate.class);
        var service = new ChatService(db, mock(ChatQueue.class), Clock.systemUTC(), mock(Provider.class));
        assertThrows(ChatService.Blocked.class, () -> service.post("fan", "go die"));
        verifyNoInteractions(db);
    }
}
