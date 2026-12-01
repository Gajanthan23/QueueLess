package com.queueless.queue;

import com.queueless.model.MarkTokenServedResult;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerServedTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    @Test
    void completionPreservesHistoryAndWaitingQueueAndReleasesCounter() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        var called = manager.callNextToken("REGISTRATION", "COUNTER-1");
        var waitingBefore = manager.getWaitingQueue("REGISTRATION");

        var result = manager.markTokenServed(" A001 ", " COUNTER-1 ");

        assertEquals(TokenStatus.SERVED, result.token().status());
        assertEquals("First", result.token().customerName());
        assertEquals("COUNTER-1", result.counterId());
        assertEquals(Map.of("tokenNumber", "A001", "counterId", "COUNTER-1",
                "tokenStatus", "SERVED"), result.toPayload());
        assertEquals(TokenStatus.CALLED, called.token().status(), "Earlier snapshots remain immutable");
        assertEquals(TokenStatus.SERVED, manager.getTokenInfo("A001").token().status());
        assertEquals(0, manager.getQueuePosition("A001"));
        assertEquals(0, manager.getEstimatedWaitingTime("A001"));
        assertEquals(waitingBefore, manager.getWaitingQueue("REGISTRATION"));
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
        assertEquals(1, manager.getQueuePosition("A002"));
        assertEquals("A002", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
    }

    @Test
    void invalidIdsAndWaitingTokensCannotChangeAssignments() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");

        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed(null, "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed(" ", "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed("A999", "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed("A001", null));
        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed("A001", " "));
        assertThrows(IllegalStateException.class, () -> manager.markTokenServed("A002", "COUNTER-1"));

        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertEquals(TokenStatus.WAITING, manager.getTokenInfo("A002").token().status());
        assertEquals(List.of("A002"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));
    }

    @Test
    void wrongCounterCannotCompleteTokenOrReleaseEitherAssignment() {
        QueueManager manager = manager();
        manager.joinQueue("Registration first", "REGISTRATION");
        manager.joinQueue("Registration second", "REGISTRATION");
        manager.joinQueue("Cashier first", "CASHIER");
        manager.joinQueue("Cashier second", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        manager.callNextToken("CASHIER", "COUNTER-2");

        var error = assertThrows(IllegalArgumentException.class,
                () -> manager.markTokenServed("A001", "COUNTER-2"));
        assertEquals("Token A001 is not assigned to counterId: COUNTER-2", error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> manager.markTokenServed("A001", "UNASSIGNED"));
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("CASHIER", "COUNTER-2"));
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("B001").token().status());
    }

    @Test
    void staleCompletionCannotReleaseCounterReassignedToAnotherService() {
        QueueManager manager = manager();
        manager.joinQueue("Registration customer", "REGISTRATION");
        manager.joinQueue("Cashier first", "CASHIER");
        manager.joinQueue("Cashier second", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        manager.markTokenServed("A001", "COUNTER-1");
        manager.callNextToken("CASHIER", "COUNTER-1");

        var duplicate = assertThrows(IllegalStateException.class,
                () -> manager.markTokenServed("A001", "COUNTER-1"));
        assertEquals("Token A001 must be CALLED before marking served", duplicate.getMessage());
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("CASHIER", "COUNTER-1"));
        assertEquals(TokenStatus.SERVED, manager.getTokenInfo("A001").token().status());
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("B001").token().status());
        assertEquals(List.of("B002"), manager.getWaitingQueue("CASHIER").waitingTokens());
    }

    @Test
    void statusFallsBackToLatestRemainingActiveCallAfterOutOfOrderCompletions() {
        QueueManager manager = manager();
        for (int i = 1; i <= 4; i++) {
            manager.joinQueue("Customer " + i, "REGISTRATION");
        }
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        manager.callNextToken("REGISTRATION", "COUNTER-2");
        manager.callNextToken("REGISTRATION", "COUNTER-3");

        manager.markTokenServed("A002", "COUNTER-2");
        assertEquals("A003", manager.getQueueStatus("REGISTRATION").currentToken());
        manager.markTokenServed("A003", "COUNTER-3");
        assertEquals("A001", manager.getQueueStatus("REGISTRATION").currentToken());
        manager.markTokenServed("A001", "COUNTER-1");
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
        assertEquals(List.of("A004"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
    }

    @Test
    void concurrentDuplicateCompletionSucceedsOnlyOnce() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<MarkTokenServedResult> first = executor.submit(() -> {
                start.await();
                return completeOrAlreadyServed(manager);
            });
            Future<MarkTokenServedResult> second = executor.submit(() -> {
                start.await();
                return completeOrAlreadyServed(manager);
            });
            start.countDown();
            var firstResult = first.get(10, TimeUnit.SECONDS);
            var secondResult = second.get(10, TimeUnit.SECONDS);

            assertTrue((firstResult == null) != (secondResult == null), "Exactly one completion must succeed");
            assertEquals(TokenStatus.SERVED, manager.getTokenInfo("A001").token().status());
            assertEquals("A002", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void completionRacingAnotherServiceCallSafelyTransfersCounter() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("Registration first", "REGISTRATION");
        manager.joinQueue("Registration second", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var completion = executor.submit(() -> {
                start.await();
                return manager.markTokenServed("A001", "COUNTER-1");
            });
            var nextCall = executor.submit(() -> {
                start.await();
                try {
                    return manager.callNextToken("CASHIER", "COUNTER-1");
                } catch (IllegalStateException ex) {
                    assertTrue(ex.getMessage().contains("is already assigned token:"));
                    return null;
                }
            });
            start.countDown();
            assertEquals(TokenStatus.SERVED, completion.get(10, TimeUnit.SECONDS).token().status());
            var next = nextCall.get(10, TimeUnit.SECONDS);
            if (next == null) {
                next = manager.callNextToken("CASHIER", "COUNTER-1");
            }
            assertEquals("B001", next.token().tokenNumber());
            assertThrows(IllegalStateException.class, () -> manager.markTokenServed("A001", "COUNTER-1"));
            assertThrows(IllegalStateException.class, () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));
            assertEquals(TokenStatus.CALLED, manager.getTokenInfo("B001").token().status());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private MarkTokenServedResult completeOrAlreadyServed(QueueManager manager) {
        try {
            return manager.markTokenServed("A001", "COUNTER-1");
        } catch (IllegalStateException ex) {
            assertEquals("Token A001 must be CALLED before marking served", ex.getMessage());
            return null;
        }
    }
}
