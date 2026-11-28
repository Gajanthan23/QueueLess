package com.queueless.queue;

import com.queueless.model.WaitingQueueResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerViewsTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    @Test
    void configuredEmptyQueuesHaveZeroCountNoCurrentTokenAndEmptyList() {
        QueueManager manager = manager();
        var status = manager.getQueueStatus("REGISTRATION");
        var waiting = manager.getWaitingQueue("REGISTRATION");

        assertEquals("REGISTRATION", status.serviceId());
        assertEquals(0, status.waitingCount());
        assertNull(status.currentToken());
        assertEquals(Set.of("serviceId", "waitingCount", "currentToken"), status.toPayload().keySet());
        assertNull(status.toPayload().get("currentToken"));
        assertEquals(0, waiting.waitingCount());
        assertEquals(List.of(), waiting.waitingTokens());
    }

    @Test
    void joinsProduceIndependentFifoViewsWithoutChangingQueueOrSequence() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        var before = manager.getWaitingTokens("REGISTRATION");

        var registration = manager.getWaitingQueue(" REGISTRATION ");
        assertEquals("REGISTRATION", registration.serviceId());
        assertEquals(List.of("A001", "A002"), registration.waitingTokens());
        assertEquals(2, registration.waitingCount());
        assertEquals(List.of("B001"), manager.getWaitingQueue("CASHIER").waitingTokens());
        assertEquals(1, manager.getQueueStatus("CASHIER").waitingCount());
        assertEquals(2, manager.getQueueStatus(" REGISTRATION ").waitingCount());
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken(),
                "The first waiting token has not been called");
        assertEquals(Map.of("serviceId", "REGISTRATION", "waitingCount", 2,
                "waitingTokens", List.of("A001", "A002")), registration.toPayload());

        assertEquals(before, manager.getWaitingTokens("REGISTRATION"));
        assertEquals("A003", manager.joinQueue("Third", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void snapshotsAndPayloadsAreImmutableAndDefensivelyCopyCallerLists() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        var status = manager.getQueueStatus("REGISTRATION");
        var waiting = manager.getWaitingQueue("REGISTRATION");

        assertThrows(UnsupportedOperationException.class, () -> waiting.waitingTokens().clear());
        assertThrows(UnsupportedOperationException.class, () -> waiting.toPayload().put("waitingCount", 99));
        assertThrows(UnsupportedOperationException.class, () -> status.toPayload().put("currentToken", "A999"));
        manager.joinQueue("Second", "REGISTRATION");
        assertEquals(1, status.waitingCount());
        assertEquals(List.of("A001"), waiting.waitingTokens());

        List<String> source = new ArrayList<>(List.of("A001"));
        WaitingQueueResult copied = new WaitingQueueResult("REGISTRATION", 1, source);
        source.add("A002");
        assertEquals(List.of("A001"), copied.waitingTokens());
        assertEquals(1, copied.waitingCount());
        assertThrows(IllegalArgumentException.class,
                () -> new WaitingQueueResult("REGISTRATION", 5, List.of("A001")));
    }

    @Test
    void rejectsBlankAndUnknownServicesForBothViewsWithoutMutation() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");

        assertThrows(IllegalArgumentException.class, () -> manager.getQueueStatus(null));
        assertThrows(IllegalArgumentException.class, () -> manager.getWaitingQueue(null));
        for (String service : List.of("", " ", "UNKNOWN")) {
            assertThrows(IllegalArgumentException.class, () -> manager.getQueueStatus(service));
            assertThrows(IllegalArgumentException.class, () -> manager.getWaitingQueue(service));
        }
        assertEquals(1, manager.getQueueStatus("REGISTRATION").waitingCount());
        assertEquals(List.of("A001"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
    }

    @Test
    void concurrentJoinsKeepEachWaitingSnapshotInternallyConsistent() throws Exception {
        QueueManager manager = manager();
        var executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 200; i++) {
                final int customer = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    String service = customer % 2 == 0 ? "REGISTRATION" : "CASHIER";
                    String prefix = customer % 2 == 0 ? "A" : "B";
                    var joined = manager.joinQueue("Customer " + customer, service);
                    var view = manager.getWaitingQueue(service);
                    assertEquals(view.waitingTokens().size(), view.waitingCount());
                    assertTrue(view.waitingTokens().contains(joined.token().tokenNumber()));
                    assertEquals(view.waitingCount(), view.waitingTokens().stream().distinct().count());
                    for (int position = 0; position < view.waitingCount(); position++) {
                        assertEquals(position + 1,
                                Integer.parseInt(view.waitingTokens().get(position).substring(prefix.length())));
                    }
                    var status = manager.getQueueStatus(service);
                    assertTrue(status.waitingCount() >= view.waitingCount(),
                            "With joins only, a later snapshot cannot have fewer waiting tokens");
                    assertNull(status.currentToken());
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
            assertEquals(100, manager.getQueueStatus("REGISTRATION").waitingCount());
            assertEquals(100, manager.getWaitingQueue("CASHIER").waitingCount());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }
}
