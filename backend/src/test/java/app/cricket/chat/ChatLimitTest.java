package app.cricket.chat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ChatLimitTest {
    @Test void rollingBoundaryAndCleanupArePerUser() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenReturn(0L);
        var limit = new ChatLimit(clock);
        assertEquals(0,limit.retryMillis("fan"));
        when(clock.millis()).thenReturn(2000L);
        for (int i=0;i<4;i++) assertEquals(0,limit.retryMillis("fan"));
        assertEquals(8000,limit.retryMillis("fan"));
        assertEquals(0,limit.retryMillis("other"));
        when(clock.millis()).thenReturn(9999L);
        limit.cleanup();
        assertEquals(1,limit.retryMillis("fan"));
        when(clock.millis()).thenReturn(10000L);
        assertEquals(0,limit.retryMillis("fan"));
        assertEquals(2000,limit.retryMillis("fan"));
        when(clock.millis()).thenReturn(20000L);
        limit.cleanup();
        assertEquals(0,limit.retryMillis("fan"));
    }

    @Test void simultaneousRequestsCannotExceedFiveAdmissions() {
        var limit = new ChatLimit(Clock.fixed(java.time.Instant.EPOCH,java.time.ZoneOffset.UTC));
        long accepted = IntStream.range(0,50).parallel().filter(i->limit.retryMillis("fan")==0).count();
        assertEquals(5,accepted);
    }
}
