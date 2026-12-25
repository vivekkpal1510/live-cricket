package app.cricket.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import app.cricket.realtime.BallQueue;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class CommentaryRecoveryTest {
    final MongoTemplate db=mock(MongoTemplate.class);
    final Provider provider=mock(Provider.class);
    final Clock clock=mock(Clock.class);
    final AtomicReference<CommentaryBank.Batch> saved=new AtomicReference<>();
    final List<String> valid=CommentaryBank.options().stream().map(List::getFirst).toList();

    CommentaryRecoveryTest() {
        when(db.findById("v1",CommentaryBank.Batch.class,"commentaryBank")).thenAnswer(i->saved.get());
        when(db.save(any(CommentaryBank.Batch.class),eq("commentaryBank"))).thenAnswer(i->{
            saved.set(i.getArgument(0));
            return saved.get();
        });
    }

    // Each check starts with a new worker, as if the backend had restarted.
    void at(long now) {
        when(clock.millis()).thenReturn(now);
        var worker=new Commentary(db,provider,new BallQueue(),clock);
        try { worker.refresh(); } finally { worker.stop(); }
    }

    @Test void failedLegacyEntryRecoversAfterTimeoutAndInvalidReply() {
        saved.set(new CommentaryBank.Batch("v1",86_400_000L,List.of(),null));
        when(provider.commentaryBatch()).thenThrow(new Provider.Unavailable())
            .thenReturn(List.of("invented")).thenReturn(valid);
        at(0);
        at(59_999);
        verify(provider).commentaryBatch();
        at(60_000);
        at(359_999);
        verify(provider,times(2)).commentaryBatch();
        at(360_000);
        assertEquals(valid,saved.get().lines());
        assertEquals(0,saved.get().failures());
        at(360_000+86_399_999);
        verify(provider,times(3)).commentaryBatch();
    }

    @Test void cooldownWinsAndRepeatedFailurePreservesLastGoodBatch() {
        saved.set(new CommentaryBank.Batch("v1",0,valid,null));
        when(provider.commentaryBatch()).thenThrow(new Provider.QuotaExceeded(180))
            .thenThrow(new Provider.Unavailable());
        at(0);
        at(179_999);
        verify(provider).commentaryBatch();
        at(180_000);
        at(480_000);
        at(480_000+86_399_999);
        verify(provider,times(3)).commentaryBatch();
        assertEquals(valid,saved.get().lines());
    }
}
