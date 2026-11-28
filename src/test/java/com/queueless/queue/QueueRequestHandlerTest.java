package com.queueless.queue;

import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.model.TokenStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class QueueRequestHandlerTest {
    private QueueManager manager() {
        return new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
    }

    private void assertCorrelatedError(QueueRequestHandler handler, Request request) {
        Response response = handler.handle(request);
        assertTrue(response.isError());
        assertEquals(request.getRequestId(), response.getRequestId());
        assertTrue(response.getPayload().isEmpty());
        assertFalse(response.getMessage().isBlank());
    }

    @Test
    void requiredFieldTypesAndMissingFieldsFailBeforeMutation() {
        QueueManager manager = manager();
        QueueRequestHandler handler = new QueueRequestHandler(manager);
        List<Request> invalid = List.of(
                new Request("missing-service", RequestType.JOIN_QUEUE, Map.of("customerName", "Madhushan")),
                new Request("numeric-name", RequestType.JOIN_QUEUE,
                        Map.of("customerName", 42, "serviceId", "REGISTRATION")),
                new Request("list-service", RequestType.JOIN_QUEUE,
                        Map.of("customerName", "Madhushan", "serviceId", List.of("REGISTRATION"))),
                new Request("blank-name", RequestType.JOIN_QUEUE,
                        Map.of("customerName", " ", "serviceId", "REGISTRATION")));
        invalid.forEach(request -> assertCorrelatedError(handler, request));

        assertEquals(0, manager.getQueueStatus("REGISTRATION").waitingCount());
        assertEquals("A001", manager.joinQueue("Valid", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void tokenSpecificEstimateRequiresTokenAndValidatesOptionalService() {
        QueueManager manager = manager();
        manager.joinQueue("Madhushan", "REGISTRATION");
        QueueRequestHandler handler = new QueueRequestHandler(manager);

        assertCorrelatedError(handler, new Request("service-only", RequestType.GET_ESTIMATED_WAIT_TIME,
                Map.of("serviceId", "REGISTRATION")));
        assertCorrelatedError(handler, new Request("numeric-token", RequestType.GET_ESTIMATED_WAIT_TIME,
                Map.of("tokenNumber", 1)));
        assertCorrelatedError(handler, new Request("numeric-service", RequestType.GET_ESTIMATED_WAIT_TIME,
                Map.of("tokenNumber", "A001", "serviceId", 42)));
        assertCorrelatedError(handler, new Request("wrong-service", RequestType.GET_ESTIMATED_WAIT_TIME,
                Map.of("tokenNumber", "A001", "serviceId", "CASHIER")));

        Response valid = handler.handle(new Request("valid-estimate", RequestType.GET_ESTIMATED_WAIT_TIME,
                Map.of("tokenNumber", " A001 ", "serviceId", " REGISTRATION ")));
        assertTrue(valid.isSuccess());
        assertEquals("A001", valid.getPayloadString("tokenNumber"));
        assertEquals(0, valid.getPayloadInt("estimatedWaitingTime"));
    }

    @Test
    void invalidOptionalReasonCannotSkipOrReleaseCounter() {
        QueueManager manager = manager();
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        QueueRequestHandler handler = new QueueRequestHandler(manager);

        assertCorrelatedError(handler, new Request("bad-reason", RequestType.SKIP_TOKEN,
                Map.of("tokenNumber", "A001", "counterId", "COUNTER-1", "reason", 99)));
        assertEquals(TokenStatus.CALLED, manager.getTokenInfo("A001").token().status());
        assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
        assertCorrelatedError(handler, new Request("counter-still-busy", RequestType.CALL_NEXT_TOKEN,
                Map.of("serviceId", "REGISTRATION", "counterId", "COUNTER-1")));

        Response skipped = handler.handle(new Request("valid-skip", RequestType.SKIP_TOKEN,
                Map.of("tokenNumber", " A001 ", "counterId", " COUNTER-1 ", "reason", " Customer absent ")));
        assertTrue(skipped.isSuccess());
        assertEquals("SKIPPED", skipped.getPayloadString("tokenStatus"));
        assertEquals("Customer absent", manager.getSkipDetails("A001").reason());
        assertEquals("A002", manager.callNextToken("REGISTRATION", "COUNTER-1").token().tokenNumber());
    }

    @Test
    void domainErrorsKeepRequestIdsAndHandlerRemainsUsableForPing() {
        QueueManager manager = manager();
        manager.joinQueue("Madhushan", "REGISTRATION");
        QueueRequestHandler handler = new QueueRequestHandler(manager);

        assertCorrelatedError(handler, new Request("unknown-token", RequestType.GET_TOKEN_INFO,
                Map.of("tokenNumber", "A999")));
        assertCorrelatedError(handler, new Request("waiting-not-called", RequestType.MARK_TOKEN_SERVED,
                Map.of("tokenNumber", "A001", "counterId", "COUNTER-1")));
        assertCorrelatedError(handler, new Request("unknown-service", RequestType.GET_WAITING_QUEUE,
                Map.of("serviceId", "UNKNOWN")));

        Response ping = handler.handle(new Request("ping-after-errors", RequestType.PING, Map.of()));
        assertTrue(ping.isSuccess());
        assertEquals("ping-after-errors", ping.getRequestId());
        assertEquals("PONG", ping.getMessage());
        assertTrue(ping.getPayload().isEmpty());
    }

    @Test
    void arithmeticFailureBecomesErrorWithoutPartiallyJoining() {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), Integer.MAX_VALUE);
        QueueRequestHandler handler = new QueueRequestHandler(manager);
        for (int i = 0; i < 2; i++) {
            assertTrue(handler.handle(new Request("join-" + i, RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Customer " + i, "serviceId", "REGISTRATION"))).isSuccess());
        }
        assertCorrelatedError(handler, new Request("overflow-join", RequestType.JOIN_QUEUE,
                Map.of("customerName", "Third", "serviceId", "REGISTRATION")));
        assertEquals(List.of("A001", "A002"), manager.getWaitingQueue("REGISTRATION").waitingTokens());
        assertThrows(IllegalArgumentException.class, () -> manager.getTokenInfo("A003"));
    }
}
