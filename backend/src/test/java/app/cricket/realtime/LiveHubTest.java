package app.cricket.realtime;

import static app.cricket.match.Scoring.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import app.cricket.match.MatchEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.socket.*;

@Timeout(12)
class LiveHubTest {
    final MatchEngine engine = mock(MatchEngine.class);
    final BallQueue queue = new BallQueue();
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    final LiveHub hub = new LiveHub(engine, queue, json, new ChatQueue());
    final List<Ball> rows = new ArrayList<>();
    final List<State> states = new ArrayList<>(List.of(demo()));

    LiveHubTest() {
        for (int i = 0; i < 300; i++) {
            var d = apply(states.getLast(), Outcome.DOT, Instant.EPOCH.plusSeconds(i));
            rows.add(d.ball());
            states.add(d.state());
        }
        when(engine.current()).thenReturn(states.getFirst());
        when(engine.ranking()).thenReturn(new app.cricket.prediction.Predictions.Ranking(1,List.of()));
        when(engine.history(anyLong(), anyLong())).thenAnswer(call -> {
            long start = call.getArgument(0), end = call.getArgument(1);
            assertTrue(end-start <= 128);
            return rows.subList((int) start, (int) end);
        });
    }

    @AfterEach void stop() { hub.stop(); }

    class Reader {
        final WebSocketSession socket = mock(WebSocketSession.class);
        final BlockingQueue<Long> received = new LinkedBlockingQueue<>();
        final BlockingQueue<Long> refreshes = new LinkedBlockingQueue<>();
        final BlockingQueue<Long> rankings = new LinkedBlockingQueue<>();
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch gate;

        Reader(String id, long since, boolean blocked) throws Exception {
            this(id,since,blocked,null);
        }

        Reader(String id,long since,boolean blocked,java.net.InetSocketAddress peer) throws Exception {
            gate = new CountDownLatch(blocked ? 1 : 0);
            when(socket.getId()).thenReturn(id);
            when(socket.isOpen()).thenReturn(true);
            when(socket.getAttributes()).thenReturn(Map.of("since",since,"peer",peer==null?id:peer.getHostString()));
            doAnswer(call -> {
                TextMessage message = call.getArgument(0);
                writing.countDown();
                gate.await();
                var frame = json.readTree(message.getPayload());
                if ("ball".equals(frame.path("type").asText())) {
                    received.add(frame.get("seq").asLong());
                } else if ("leaderboard".equals(frame.path("type").asText())) {
                    rankings.add(frame.get("gameId").asLong());
                } else {
                    refreshes.add(frame.get("lastSeq").asLong());
                }
                return null;
            }).when(socket).sendMessage(any());
            hub.afterConnectionEstablished(socket);
        }

        void expect(long seq) throws Exception { assertEquals(seq, received.poll(3,SECONDS)); }
    }

    @Test void buffersWhileReplayingAcrossBatchesAndDeduplicates() throws Exception {
        when(engine.current()).thenReturn(states.get(260));
        hub.dispatch(rows.get(258));
        Reader fan = new Reader("catchup", 4, true);
        assertTrue(fan.writing.await(3,SECONDS));
        // Hold the replay writer while an overlapping event and a new delivery arrive.
        hub.dispatch(rows.get(259));
        hub.dispatch(rows.get(260));
        hub.dispatch(rows.get(260));
        fan.gate.countDown();
        for (long seq=5;seq<=261;seq++) fan.expect(seq);
        assertTrue(fan.received.isEmpty());
    }

    @Test void missingRangeIsRecoveredBeforeNewerDelivery() throws Exception {
        Reader fan = new Reader("gap",0,false);
        hub.dispatch(rows.get(2));
        hub.dispatch(rows.get(0));
        hub.dispatch(rows.get(3));
        for (long seq=1;seq<=4;seq++) fan.expect(seq);
        assertEquals(1L,fan.refreshes.poll(3,SECONDS));
    }

    @Test void liveGapRepairDoesNotRepeatCompletedCommentary() throws Exception {
        var saved=json.valueToTree(rows.getFirst());
        ((com.fasterxml.jackson.databind.node.ObjectNode)saved).put("commentary","A completed line.");
        rows.set(0,json.treeToValue(saved,Ball.class));
        assertNotNull(rows.getFirst().commentary());
        Reader fan=new Reader("recovered",0,false);
        hub.dispatch(rows.get(1));
        fan.expect(1);
        fan.expect(2);
        verify(fan.socket,never()).sendMessage(argThat(msg->msg.getPayload().toString().contains("commentary")));
        assertNotNull(rows.getFirst().commentary());
    }

    @Test void periodicReconciliationFindsLostFinalNotification() throws Exception {
        hub.start();
        Reader fan = new Reader("lost",0,false);
        queue.publish(rows.getFirst());
        fan.expect(1);
        when(engine.current()).thenReturn(states.get(2));
        fan.expect(2);
        assertTrue(fan.received.isEmpty());
    }

    @Test void liveFramesAreSharedAndOrderedEvenForClientsBehindOneAddress() throws Exception {
        var clients = new ArrayList<Reader>();
        var peer = new java.net.InetSocketAddress("127.0.0.1",1234);
        for (int i=0;i<50;i++) clients.add(new Reader("shared-"+i,0,false,peer));
        hub.dispatch(rows.getFirst());
        hub.dispatch(rows.get(1));
        for (Reader fan : clients) {
            fan.expect(1);
            fan.expect(2);
            assertEquals(1L,fan.refreshes.poll(3,SECONDS));
        }
        var first = org.mockito.ArgumentCaptor.forClass(TextMessage.class);
        verify(clients.getFirst().socket,times(3)).sendMessage(first.capture());
        for (Reader fan : clients) {
            var ordered = inOrder(fan.socket);
            for (var frame : first.getAllValues()) ordered.verify(fan.socket).sendMessage(same(frame));
        }
        assertEquals(0,LiveHub.spacingNanos(0,1));
        assertTrue(LiveHub.spacingNanos(1,50)>0);
        assertEquals(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(24),LiveHub.spacingNanos(9999,10000));
    }

    @Test void onlyLiveDeliveriesTriggerBoundedProbesAndMatchingPongStopsThem() throws Exception {
        hub.deliveryProbes = true;
        when(engine.current()).thenReturn(states.get(1));
        var socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("probe");
        when(socket.getAttributes()).thenReturn(Map.of("since",0L));
        when(socket.isOpen()).thenReturn(true);
        BlockingQueue<WebSocketMessage<?>> sent = new LinkedBlockingQueue<>();
        doAnswer(call -> { sent.add(call.getArgument(0)); return null; }).when(socket).sendMessage(any());
        hub.afterConnectionEstablished(socket);
        assertInstanceOf(TextMessage.class,sent.poll(1,SECONDS));
        assertInstanceOf(TextMessage.class,sent.poll(1,SECONDS));
        assertNull(sent.poll(150,java.util.concurrent.TimeUnit.MILLISECONDS));
        hub.dispatch(rows.get(1));
        assertInstanceOf(TextMessage.class,sent.poll(1,SECONDS));
        var first = assertInstanceOf(PingMessage.class,sent.poll(1,SECONDS));
        assertEquals(2L,first.getPayload().getLong(0));
        hub.handlePongMessage(socket,new PongMessage(first.getPayload()));
        assertNull(sent.poll(250,java.util.concurrent.TimeUnit.MILLISECONDS));
        hub.dispatch(rows.get(2));
        assertInstanceOf(TextMessage.class,sent.poll(1,SECONDS));
        hub.handlePongMessage(socket,new PongMessage(first.getPayload()));
        for (int i=0;i<3;i++) assertInstanceOf(PingMessage.class,sent.poll(1,SECONDS));
        assertNull(sent.poll(150,java.util.concurrent.TimeUnit.MILLISECONDS));
    }

    @Test void slowWriterIsClosedWithoutHoldingUpHealthyFan() throws Exception {
        Reader slow = new Reader("slow",0,true);
        Reader fast = new Reader("fast",0,false);
        hub.dispatch(rows.getFirst());
        assertTrue(slow.writing.await(3,SECONDS));
        fast.expect(1);
        for (int i=1;i<80;i++) {
            hub.dispatch(rows.get(i));
            fast.expect(i+1);
        }
        assertEquals(1L,fast.rankings.poll(3,SECONDS));
        verify(slow.socket,timeout(2000)).close(argThat(status->status.getCode()==1013));
        verify(fast.socket,never()).close(any());
    }
}
