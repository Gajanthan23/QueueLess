package com.queueless.queue;

import com.queueless.model.SkipTokenResult;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerSkipTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    @Test
    void skipRetainsReasonAndHistoryAndReleasesCounterWithoutChangingWaitingQueue() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        var called = manager.callNextToken("REGISTRATION", "COUNTER-1");
        var before = manager.getWaitingQueue("REGISTRATION");

        SkipTokenResult result = manager.skipToken(" A001 ", " COUNTER-1 ", " Customer absent ");

        assertEquals(TokenStatus.SKIPPED, result.token().status());
        assertEquals("COUNTER-1", result.counterId());
        assertEquals("Customer absent", result.reason());
        assertEquals(result, manager.getSkipDetails(" A001 "));
        assertEquals(Map.of("tokenNumber", "A001", "counterId", "COUNTER-1",
                "tokenStatus", "SKIPPED"), result.toPayload());
        assertThrows(UnsupportedOperationException.class, () -> result.toPayload().clear());
        assertEquals(TokenStatus.CALLED, called.token().status());
        assertEquals(TokenStatus.SKIPPED, manager.getTokenInfo("A001").token().status());
        assertEquals(0, manager.getQueuePosition("A001"));
        assertEquals(0, manager.getEstimatedWaitingTime("A001"));
        assertEquals(before, manager.getWaitingQueue("REGISTRATION"));
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
        assertEquals("A002", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
        assertEquals("Customer absent", manager.getSkipDetails("A001").reason());
    }

    @Test
    void omittedAndBlankReasonsAreStoredAsAbsent() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        assertNull(manager.skipToken("A001", "COUNTER-1").reason());
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        assertNull(manager.skipToken("A002", "COUNTER-1", " ").reason());
        assertNull(manager.getSkipDetails("A001").reason());
        assertNull(manager.getSkipDetails("A002").reason());
    }

    @Test
    void invalidInputsWaitingAndServedTokensCannotBeSkipped() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");

        assertThrows(IllegalArgumentException.class, () -> manager.skipToken(null, "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.skipToken(" ", "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.skipToken("A999", "COUNTER-1"));
        assertThrows(IllegalArgumentException.class, () -> manager.skipToken("A001", null));
        assertThrows(IllegalArgumentException.class, () -> manager.skipToken("A001", " "));
        assertThrows(IllegalStateException.class, () -> manager.skipToken("A002", "COUNTER-1"));
        assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
        assertThrows(IllegalArgumentException.class, () -> manager.getSkipDetails("UNKNOWN"));
        assertThrows(IllegalArgumentException.class, () -> manager.getSkipDetails(null));
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));

        manager.markTokenServed("A001", "COUNTER-1");
        assertThrows(IllegalStateException.class, () -> manager.skipToken("A001", "COUNTER-1"));
        assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
        assertEquals(TokenStatus.SERVED, manager.getTokenInfo("A001").token().status());
        assertEquals(List.of("A002"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
    }

    @Test
    void wrongCounterCannotReleaseAssignmentsOrWriteSkipHistory() {
        QueueManager manager = manager();
        manager.joinQueue("Registration first", "REGISTRATION");
        manager.joinQueue("Registration second", "REGISTRATION");
        manager.joinQueue("Cashier first", "CASHIER");
        manager.joinQueue("Cashier second", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        manager.callNextToken("CASHIER", "COUNTER-2");

        var wrong = assertThrows(IllegalArgumentException.class,
                () -> manager.skipToken("A001", "COUNTER-2", "Wrong counter reason"));
        assertEquals("Token A001 is not assigned to counterId: COUNTER-2", wrong.getMessage());
        assertThrows(IllegalArgumentException.class, () -> manager.skipToken("A001", "UNASSIGNED"));
        assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("REGISTRATION", "COUNTER-1"));
        assertThrows(IllegalStateException.class, () -> manager.callNextToken("CASHIER", "COUNTER-2"));
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("B001").token().status());
    }

    @Test
    void skippingOutOfOrderMaintainsLatestActiveCallAndWaitingQueue() {
        QueueManager manager = manager();
        for (int i = 1; i <= 4; i++) {
            manager.joinQueue("Customer " + i, "REGISTRATION");
        }
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        manager.callNextToken("REGISTRATION", "COUNTER-2");
        manager.callNextToken("REGISTRATION", "COUNTER-3");

        manager.skipToken("A002", "COUNTER-2", "Absent");
        assertEquals("A003", manager.getQueueStatus("REGISTRATION").currentToken());
        manager.skipToken("A003", "COUNTER-3");
        assertEquals("A001", manager.getQueueStatus("REGISTRATION").currentToken());
        manager.markTokenServed("A001", "COUNTER-1");
        assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
        assertEquals(List.of("A004"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
    }

    @Test
    void concurrentDuplicateSkipsSucceedOnceAndStaleRetryCannotReleaseReassignedCounter() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("Registration customer", "REGISTRATION");
        manager.joinQueue("Cashier first", "CASHIER");
        manager.joinQueue("Cashier second", "CASHIER");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<SkipTokenResult> first = executor.submit(() -> {
                start.await();
                return skipOrAlreadyFinished(manager, "First reason");
            });
            Future<SkipTokenResult> second = executor.submit(() -> {
                start.await();
                return skipOrAlreadyFinished(manager, "Second reason");
            });
            start.countDown();
            var firstResult = first.get(10, TimeUnit.SECONDS);
            var secondResult = second.get(10, TimeUnit.SECONDS);
            assertTrue((firstResult == null) != (secondResult == null));
            SkipTokenResult winner = firstResult != null ? firstResult : secondResult;
            assertEquals(winner, manager.getSkipDetails("A001"));

            assertEquals("B001", manager.callNextToken("CASHIER", "COUNTER-1").token().tokenNumber());
            assertThrows(IllegalStateException.class,
                    () -> manager.skipToken("A001", "COUNTER-1", "Overwrite reason"));
            assertThrows(IllegalStateException.class, () -> manager.markTokenServed("A001", "COUNTER-1"));
            assertThrows(IllegalStateException.class, () -> manager.callNextToken("CASHIER", "COUNTER-1"));
            assertEquals(winner.reason(), manager.getSkipDetails("A001").reason());
            assertEquals(TokenStatus.CALLED, manager.getTokenInfo("B001").token().status());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void competingSkipAndServedRequestsHaveExactlyOneTerminalOutcome() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<TokenStatus> skip = executor.submit(() -> {
                start.await();
                try {
                    return manager.skipToken("A001", "COUNTER-1", "Customer absent").token().status();
                } catch (IllegalStateException ex) {
                    assertEquals("Token A001 must be CALLED before skipping", ex.getMessage());
                    return null;
                }
            });
            Future<TokenStatus> served = executor.submit(() -> {
                start.await();
                try {
                    return manager.markTokenServed("A001", "COUNTER-1").token().status();
                } catch (IllegalStateException ex) {
                    assertEquals("Token A001 must be CALLED before marking served", ex.getMessage());
                    return null;
                }
            });
            start.countDown();
            TokenStatus skippedStatus = skip.get(10, TimeUnit.SECONDS);
            TokenStatus servedStatus = served.get(10, TimeUnit.SECONDS);
            assertTrue((skippedStatus == null) != (servedStatus == null));
            TokenStatus winner = skippedStatus != null ? skippedStatus : servedStatus;
            assertEquals(winner, manager.getTokenInfo("A001").token().status());
            if (winner == TokenStatus.SKIPPED) {
                assertEquals("Customer absent", manager.getSkipDetails("A001").reason());
            } else {
                assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
            }
            assertEquals("A002", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private SkipTokenResult skipOrAlreadyFinished(QueueManager manager, String reason) {
        try {
            return manager.skipToken("A001", "COUNTER-1", reason);
        } catch (IllegalStateException ex) {
            assertEquals("Token A001 must be CALLED before skipping", ex.getMessage());
            return null;
        }
    }
}
