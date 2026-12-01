package com.queueless.queue;

import com.queueless.common.MessageProtocol;
import com.queueless.model.JoinQueueResult;
import com.queueless.model.Token;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    @Test
    void firstCustomerReceivesWaitingTokenAndZeroEstimate() {
        QueueManager manager = manager();
        JoinQueueResult result = manager.joinQueue(" Madhushan ", " REGISTRATION ");

        assertEquals(new Token("A001", "Madhushan", "REGISTRATION", TokenStatus.WAITING), result.token());
        assertEquals(1, result.position());
        assertEquals(0, result.estimatedWaitingTime());
    }

    @Test
    void joiningPreservesFifoOrderAndCalculatesMinutesFromCustomersAhead() {
        QueueManager manager = manager();
        JoinQueueResult first = manager.joinQueue("First", "REGISTRATION");
        JoinQueueResult second = manager.joinQueue("Second", "REGISTRATION");
        JoinQueueResult third = manager.joinQueue("Third", "REGISTRATION");

        assertEquals(List.of("A001", "A002", "A003"),
                manager.getWaitingTokens("REGISTRATION").stream().map(Token::tokenNumber).toList());
        assertEquals(2, second.position());
        assertEquals(5, second.estimatedWaitingTime());
        assertEquals(3, third.position());
        assertEquals(10, third.estimatedWaitingTime());
        assertEquals(1, first.position(), "Join results remain snapshots after later joins");
    }

    @Test
    void servicesHaveIndependentQueuesAndSequences() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        JoinQueueResult cashier = manager.joinQueue("Third", "CASHIER");

        assertEquals("B001", cashier.token().tokenNumber());
        assertEquals(1, cashier.position());
        assertEquals(0, cashier.estimatedWaitingTime());
        assertEquals(2, manager.getWaitingTokens("REGISTRATION").size());
        assertEquals(1, manager.getWaitingTokens("CASHIER").size());
    }

    @Test
    void invalidJoinDoesNotEnqueueOrConsumeTokenNumbers() {
        QueueManager manager = manager();
        assertThrows(IllegalArgumentException.class, () -> manager.joinQueue(null, "REGISTRATION"));
        assertThrows(IllegalArgumentException.class, () -> manager.joinQueue(" ", "REGISTRATION"));
        assertThrows(IllegalArgumentException.class, () -> manager.joinQueue("Name", null));
        assertThrows(IllegalArgumentException.class, () -> manager.joinQueue("Name", " "));
        assertThrows(IllegalArgumentException.class, () -> manager.joinQueue("Name", "UNKNOWN"));

        assertTrue(manager.getWaitingTokens("REGISTRATION").isEmpty());
        assertEquals("A001", manager.joinQueue("Valid", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void snapshotsCannotMutateQueueAndDoNotChangeAfterAnotherJoin() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        List<Token> snapshot = manager.getWaitingTokens("REGISTRATION");

        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        manager.joinQueue("Second", "REGISTRATION");
        assertEquals(1, snapshot.size());
        assertEquals(2, manager.getWaitingTokens("REGISTRATION").size());
        assertThrows(IllegalArgumentException.class, () -> manager.getWaitingTokens("UNKNOWN"));
    }

    @Test
    void configurationRejectsAmbiguousPrefixesAndInvalidServices() {
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(null, 5));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of(), 5));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of(" ", "A"), 5));
        assertThrows(IllegalArgumentException.class,
                () -> new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "A"), 5));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of("SERVICE", "A1"), 5));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of("SERVICE", "a"), 5));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of("SERVICE", "A"), 0));
        assertThrows(IllegalArgumentException.class, () -> new QueueManager(Map.of("SERVICE", "A"), -1));
        assertThrows(IllegalArgumentException.class,
                () -> new QueueManager(Map.of("SERVICE", "A", " SERVICE ", "B"), 5));
    }

    @Test
    void laterConfigurationChangesCannotAlterRegisteredServices() {
        Map<String, String> configuration = new HashMap<>(Map.of("REGISTRATION", "A"));
        QueueManager manager = new QueueManager(configuration, 5);
        configuration.clear();

        assertEquals("A001", manager.joinQueue("Name", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void payloadRoundTripsThroughExistingProtocol() {
        QueueManager manager = manager();
        JoinQueueResult result = manager.joinQueue("Madhushan", "REGISTRATION");
        var response = MessageProtocol.Response.success("join-1", "Successfully joined queue", result.toPayload());
        var decoded = MessageProtocol.deserializeResponse(MessageProtocol.serializeResponse(response));

        assertEquals("join-1", decoded.getRequestId());
        assertTrue(decoded.isSuccess());
        assertEquals("A001", decoded.getPayloadString("tokenNumber"));
        assertEquals("REGISTRATION", decoded.getPayloadString("serviceId"));
        assertEquals(1, decoded.getPayloadInt("position"));
        assertEquals(0, decoded.getPayloadInt("estimatedWaitingTime"));
    }

    @Test
    void numberingGrowsBeyondThreeDigits() {
        QueueManager manager = manager();
        JoinQueueResult result = null;
        for (int i = 0; i < 1000; i++) {
            result = manager.joinQueue("Customer " + i, "REGISTRATION");
        }
        assertNotNull(result);
        assertEquals("A1000", result.token().tokenNumber());
        assertEquals(1000, result.position());
    }

    @Test
    void overflowDoesNotPartiallyChangeQueueOrSequence() {
        QueueManager manager = new QueueManager(Map.of("SERVICE", "A"), Integer.MAX_VALUE);
        manager.joinQueue("First", "SERVICE");
        manager.joinQueue("Second", "SERVICE");

        assertThrows(ArithmeticException.class, () -> manager.joinQueue("Third", "SERVICE"));
        assertThrows(ArithmeticException.class, () -> manager.joinQueue("Retry", "SERVICE"));
        assertEquals(List.of("A001", "A002"),
                manager.getWaitingTokens("SERVICE").stream().map(Token::tokenNumber).toList());
    }

    @Test
    void concurrentJoinsHaveUniqueTokensAndAtomicPositionsAcrossServices() throws Exception {
        QueueManager manager = manager();
        var executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<JoinQueueResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 200; i++) {
                final int customer = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    return manager.joinQueue("Customer " + customer,
                            customer % 2 == 0 ? "REGISTRATION" : "CASHIER");
                }));
            }
            start.countDown();
            List<JoinQueueResult> results = new ArrayList<>();
            for (Future<JoinQueueResult> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }

            assertEquals(200, results.stream().map(r -> r.token().tokenNumber()).distinct().count());
            for (String service : List.of("REGISTRATION", "CASHIER")) {
                List<JoinQueueResult> serviceResults = results.stream()
                        .filter(r -> r.token().serviceId().equals(service)).toList();
                assertEquals(IntStream.rangeClosed(1, 100).boxed().toList(),
                        serviceResults.stream().map(JoinQueueResult::position).sorted().toList());
                for (JoinQueueResult result : serviceResults) {
                    assertEquals(result.position(),
                            Integer.parseInt(result.token().tokenNumber().substring(1)));
                    assertEquals((result.position() - 1) * 5, result.estimatedWaitingTime());
                }
                assertEquals(IntStream.rangeClosed(1, 100).boxed().toList(),
                        manager.getWaitingTokens(service).stream()
                                .map(t -> Integer.parseInt(t.tokenNumber().substring(1))).toList());
            }
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }
}
