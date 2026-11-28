package com.queueless.queue;

import com.queueless.model.CallNextTokenResult;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerCallNextTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    @Test
    void callsFifoHeadAndUpdatesTokenPositionEstimateAndQueueViews() {
        QueueManager manager = manager();
        var joined = manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Third", "REGISTRATION");
        var oldInfo = manager.getTokenInfo("A001");
        var oldView = manager.getWaitingQueue("REGISTRATION");

        var called = manager.callNextToken(" REGISTRATION ", " COUNTER-1 ");

        assertEquals("A001", called.token().tokenNumber());
        assertEquals("COUNTER-1", called.counterId());
        assertEquals(TokenStatus.CALLED, called.token().status());
        assertEquals("First", called.token().customerName());
        assertEquals(Map.of("serviceId", "REGISTRATION", "counterId", "COUNTER-1",
                "calledToken", "A001"), called.toPayload());
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertEquals(0, manager.getQueuePosition("A001"));
        assertEquals(0, manager.getEstimatedWaitingTime("A001", "REGISTRATION"));
        assertEquals(List.of("A002", "A003"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
        assertEquals(2, manager.getQueueStatus("REGISTRATION").waitingCount());
        assertEquals("A001", manager.getQueueStatus("REGISTRATION").currentToken());
        assertEquals(1, manager.getQueuePosition("A002"));
        assertEquals(2, manager.getQueuePosition("A003"));
        assertEquals(0, manager.getEstimatedWaitingTime("A002"));
        assertEquals(5, manager.getEstimatedWaitingTime("A003"));
        assertEquals(TokenStatus.WAITING, oldInfo.token().status());
        assertEquals(TokenStatus.WAITING, joined.token().status());
        assertEquals(List.of("A001", "A002", "A003"), oldView.waitingTokens());
        assertEquals(0, manager.getQueueStatus("CASHIER").waitingCount());
        assertNull(manager.getQueueStatus("CASHIER").currentToken());
        assertEquals("A004", manager.joinQueue("Fourth", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void invalidIdsNeverRemoveOrChangeWaitingTokens() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");

        assertThrows(IllegalArgumentException.class, () -> manager.callNextToken(null, "C1"));
        assertThrows(IllegalArgumentException.class, () -> manager.callNextToken(" ", "C1"));
        assertThrows(IllegalArgumentException.class, () -> manager.callNextToken("UNKNOWN", "C1"));
        assertThrows(IllegalArgumentException.class, () -> manager.callNextToken("REGISTRATION", null));
        assertThrows(IllegalArgumentException.class, () -> manager.callNextToken("REGISTRATION", " "));

        assertEquals(List.of("A001"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
        assertEquals(TokenStatus.WAITING, manager.getTokenInfo("A001").token().status());
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
    }

    @Test
    void emptyQueueFailureDoesNotReserveCounter() {
        QueueManager manager = manager();
        var error = assertThrows(IllegalStateException.class,
                () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));
        assertEquals("No waiting tokens for serviceId: REGISTRATION", error.getMessage());

        manager.joinQueue("Later customer", "REGISTRATION");
        assertEquals("A001", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
    }

    @Test
    void assignedCounterCannotTakeAnotherTokenFromAnyService() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");

        var sameService = assertThrows(IllegalStateException.class,
                () -> manager.callNextToken("REGISTRATION", " COUNTER-1 "));
        var otherService = assertThrows(IllegalStateException.class,
                () -> manager.callNextToken("CASHIER", "COUNTER-1"));
        assertEquals("Counter COUNTER-1 is already assigned token: A001", sameService.getMessage());
        assertEquals(sameService.getMessage(), otherService.getMessage());
        assertEquals(List.of("A002"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
        assertEquals(List.of("B001"), manager.getWaitingQueue("CASHIER").waitingTokens());
        assertEquals("B001", manager.callNextToken("CASHIER", "COUNTER-2").token().tokenNumber());
    }

    @Test
    void twoCountersCallingConcurrentlyReceiveDistinctFifoTokens() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Third", "REGISTRATION");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<CallNextTokenResult> first = executor.submit(() -> {
                start.await();
                return manager.callNextToken("REGISTRATION", "COUNTER-1");
            });
            Future<CallNextTokenResult> second = executor.submit(() -> {
                start.await();
                return manager.callNextToken("REGISTRATION", "COUNTER-2");
            });
            start.countDown();
            var firstResult = first.get(10, TimeUnit.SECONDS);
            var secondResult = second.get(10, TimeUnit.SECONDS);

            assertEquals(Set.of("A001", "A002"), new HashSet<>(List.of(
                    firstResult.token().tokenNumber(), secondResult.token().tokenNumber())));
            assertEquals("COUNTER-1", firstResult.counterId());
            assertEquals("COUNTER-2", secondResult.counterId());
            assertEquals(List.of("A003"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
            assertEquals("A002", manager.getQueueStatus("REGISTRATION").currentToken());
            assertEquals(1, manager.getQueuePosition("A003"));
            assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
            assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A002").token().status());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void twoServicesCannotConcurrentlyClaimTheSameCounter() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("Registration customer", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<CallNextTokenResult> registration = executor.submit(() -> {
                start.await();
                return callOrBusy(manager, "REGISTRATION");
            });
            Future<CallNextTokenResult> cashier = executor.submit(() -> {
                start.await();
                return callOrBusy(manager, "CASHIER");
            });
            start.countDown();
            var first = registration.get(10, TimeUnit.SECONDS);
            var second = cashier.get(10, TimeUnit.SECONDS);

            assertTrue((first == null) != (second == null), "Exactly one service may claim the counter");
            CallNextTokenResult winner = first != null ? first : second;
            String other = winner.token().serviceId().equals("REGISTRATION") ? "CASHIER" : "REGISTRATION";
            assertEquals(0, manager.getWaitingQueue(winner.token().serviceId()).waitingCount());
            assertEquals(1, manager.getWaitingQueue(other).waitingCount());
            assertNotNull(manager.callNextToken(other, "COUNTER-2"));
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private CallNextTokenResult callOrBusy(QueueManager manager, String service) {
        try {
            return manager.callNextToken(service, "SHARED-COUNTER");
        } catch (IllegalStateException ex) {
            assertTrue(ex.getMessage().contains("is already assigned token:"));
            return null;
        }
    }
}
