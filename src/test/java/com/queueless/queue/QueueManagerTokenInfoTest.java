package com.queueless.queue;

import com.queueless.model.TokenInfoResult;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerTokenInfoTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "AA"), 5);
    }

    @Test
    void retrievesTokenDetailsAndCurrentPositionWithoutChangingQueue() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        var joined = manager.joinQueue("Madhushan", "REGISTRATION");
        manager.joinQueue("Third", "REGISTRATION");
        var before = manager.getWaitingTokens("REGISTRATION");

        TokenInfoResult info = manager.getTokenInfo(joined.token().tokenNumber());

        assertEquals(joined.token(), info.token());
        assertEquals("Madhushan", info.token().customerName());
        assertEquals(TokenStatus.WAITING, info.token().status());
        assertEquals(2, info.position());
        assertEquals(info, manager.getTokenInfo("A002"));
        assertEquals(before, manager.getWaitingTokens("REGISTRATION"));
    }

    @Test
    void looksUpTokensAcrossServicesEvenWhenPrefixesOverlap() {
        QueueManager manager = manager();
        manager.joinQueue("Registration first", "REGISTRATION");
        manager.joinQueue("Registration second", "REGISTRATION");
        manager.joinQueue("Cashier first", "CASHIER");

        assertEquals("REGISTRATION", manager.getTokenInfo("A002").token().serviceId());
        assertEquals(2, manager.getTokenInfo("A002").position());
        assertEquals("CASHIER", manager.getTokenInfo("AA001").token().serviceId());
        assertEquals(1, manager.getTokenInfo("AA001").position());
    }

    @Test
    void trimsTokenNumbersAndRejectsBlankOrUnknownTokensWithoutMutation() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        assertEquals("A001", manager.getTokenInfo(" A001 ").token().tokenNumber());

        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo(null));
        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo(""));
        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo(" "));
        var error = assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo("A999"));
        assertEquals("Unknown tokenNumber: A999", error.getMessage());
        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo("a001"));

        assertEquals(1, manager.getWaitingTokens("REGISTRATION").size());
        assertEquals("A002", manager.joinQueue("Second", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void returnsImmutablePayloadWithExactProtocolFields() {
        QueueManager manager = manager();
        manager.joinQueue("Madhushan", "REGISTRATION");
        TokenInfoResult info = manager.getTokenInfo("A001");

        assertEquals(Map.of("tokenNumber", "A001", "serviceId", "REGISTRATION",
                "status", "WAITING", "position", 1), info.toPayload());
        assertThrows(UnsupportedOperationException.class, () -> info.toPayload().put("position", 99));

        manager.joinQueue("Later customer", "REGISTRATION");
        assertEquals(1, info.position());
        assertEquals("Madhushan", info.token().customerName());
    }

    @Test
    void failedJoinDoesNotPublishPhantomTokenToLookupIndex() {
        QueueManager manager = new QueueManager(Map.of("SERVICE", "A"), Integer.MAX_VALUE);
        manager.joinQueue("First", "SERVICE");
        manager.joinQueue("Second", "SERVICE");

        assertThrows(ArithmeticException.class, () -> manager.joinQueue("Third", "SERVICE"));
        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo("A003"));
        assertEquals(2, manager.getTokenInfo("A002").position());
    }

    @Test
    void concurrentJoinsAndLookupsSeeCompleteConsistentTokens() throws Exception {
        QueueManager manager = manager();
        manager.joinQueue("Seed", "REGISTRATION");
        var executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TokenInfoResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 200; i++) {
                final int customer = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    String service = customer % 2 == 0 ? "REGISTRATION" : "CASHIER";
                    var joined = manager.joinQueue("Customer " + customer, service);
                    TokenInfoResult info = manager.getTokenInfo(joined.token().tokenNumber());
                    assertEquals(joined.token(), info.token());
                    assertEquals(joined.position(), info.position());
                    assertEquals(1, manager.getTokenInfo("A001").position());
                    return info;
                }));
            }
            start.countDown();
            for (Future<TokenInfoResult> future : futures) {
                assertEquals(TokenStatus.WAITING, future.get(10, TimeUnit.SECONDS).token().status());
            }
            assertEquals(101, manager.getWaitingTokens("REGISTRATION").size());
            assertEquals(100, manager.getWaitingTokens("CASHIER").size());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }
}
