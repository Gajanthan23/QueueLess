package com.queueless.queue;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QueueManagerWaitingTimeTest {
    @Test
    void estimatesUseConfiguredMinutesAndMatchJoinResultsWithoutChangingQueues() {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 7);
        var first = manager.joinQueue("First", "REGISTRATION");
        var second = manager.joinQueue("Second", "REGISTRATION");
        var third = manager.joinQueue("Third", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        var before = manager.getWaitingTokens("REGISTRATION");

        assertEquals(0, manager.getEstimatedWaitingTime("A001"));
        assertEquals(7, manager.getEstimatedWaitingTime("A002"));
        assertEquals(14, manager.getEstimatedWaitingTime("A003"));
        assertEquals(0, manager.getEstimatedWaitingTime("B001"));
        assertEquals(first.estimatedWaitingTime(), manager.getEstimatedWaitingTime("A001"));
        assertEquals(second.estimatedWaitingTime(), manager.getEstimatedWaitingTime("A002"));
        assertEquals(third.estimatedWaitingTime(), manager.getEstimatedWaitingTime("A003"));
        assertEquals(before, manager.getWaitingTokens("REGISTRATION"));

        assertEquals("A004", manager.joinQueue("Fourth", "REGISTRATION").token().tokenNumber());
        assertEquals(14, manager.getEstimatedWaitingTime("A003"),
                "Customers joining behind a token do not increase its waiting time");
    }

    @Test
    void validatesIssuedTokenAndTrimsItsNumber() {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");

        assertEquals(5, manager.getEstimatedWaitingTime(" A002 "));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime(null));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime(""));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime(" "));
        var unknown = assertThrows(IllegalArgumentException.class,
                () -> manager.getEstimatedWaitingTime("A999"));
        assertEquals("Unknown tokenNumber: A999", unknown.getMessage());
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime("a002"));
        assertEquals(2, manager.getWaitingTokens("REGISTRATION").size());
    }

    @Test
    void optionalServiceMustBeConfiguredAndMatchTheToken() {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");

        assertEquals(5, manager.getEstimatedWaitingTime("A002", null));
        assertEquals(5, manager.getEstimatedWaitingTime(" A002 ", " REGISTRATION "));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime("A002", ""));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime("A002", " "));
        var unknownService = assertThrows(IllegalArgumentException.class,
                () -> manager.getEstimatedWaitingTime("A002", "UNKNOWN"));
        assertEquals("Unknown serviceId: UNKNOWN", unknownService.getMessage());
        var mismatch = assertThrows(IllegalArgumentException.class,
                () -> manager.getEstimatedWaitingTime("A002", "CASHIER"));
        assertEquals("Token A002 does not belong to serviceId: CASHIER", mismatch.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> manager.getEstimatedWaitingTime(null, "REGISTRATION"));
        assertThrows(IllegalArgumentException.class,
                () -> manager.getEstimatedWaitingTime("A999", "REGISTRATION"));
        assertEquals(2, manager.getWaitingTokens("REGISTRATION").size());
        assertTrue(manager.getWaitingTokens("CASHIER").isEmpty());
    }

    @Test
    void largestIntegerEstimateRemainsValidAndOverflowingJoinDoesNotChangeIt() {
        QueueManager manager = new QueueManager(Map.of("SERVICE", "A"), Integer.MAX_VALUE);
        manager.joinQueue("First", "SERVICE");
        var second = manager.joinQueue("Second", "SERVICE");

        assertEquals(0, manager.getEstimatedWaitingTime("A001"));
        assertEquals(Integer.MAX_VALUE, manager.getEstimatedWaitingTime("A002"));
        assertEquals(second.estimatedWaitingTime(), manager.getEstimatedWaitingTime("A002"));
        assertThrows(ArithmeticException.class, () -> manager.joinQueue("Third", "SERVICE"));
        assertThrows(IllegalArgumentException.class, () -> manager.getEstimatedWaitingTime("A003"));
        assertEquals(Integer.MAX_VALUE, manager.getEstimatedWaitingTime("A002"));
        assertEquals(2, manager.getWaitingTokens("SERVICE").size());
    }
}
