package com.queueless.client;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.queue.QueueManager;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Real TCP tests for staff calling and customer updates; production NIO routing remains pending. */
class QueueCallNextIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handle(request, manager));
    }

    private Response handle(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            String token = request.getPayloadString("tokenNumber");
            String service = request.getPayloadString("serviceId");
            Map<String, Object> payload = switch (request.getType()) {
                case JOIN_QUEUE -> manager.joinQueue(request.getPayloadString("customerName"), service).toPayload();
                case CALL_NEXT_TOKEN -> manager.callNextToken(service,
                        request.getPayloadString("counterId")).toPayload();
                case GET_TOKEN_INFO -> manager.getTokenInfo(token).toPayload();
                case GET_QUEUE_POSITION -> Map.of("tokenNumber", token.trim(),
                        "position", manager.getQueuePosition(token));
                case GET_ESTIMATED_WAIT_TIME -> Map.of("tokenNumber", token.trim(),
                        "estimatedWaitingTime", manager.getEstimatedWaitingTime(token, service));
                case GET_QUEUE_STATUS -> manager.getQueueStatus(service).toPayload();
                case GET_WAITING_QUEUE -> manager.getWaitingQueue(service).toPayload();
                default -> throw new IllegalArgumentException("Unsupported operation in test server");
            };
            return Response.success(request.getRequestId(), "Queue operation completed", payload);
        } catch (IllegalArgumentException | IllegalStateException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void staffCallsHeadAndCustomerReadsUpdatedTokenPositionWaitAndQueueViews() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                customer.requireSuccess(customer.joinQueue("First", "REGISTRATION"));
                customer.requireSuccess(customer.joinQueue("Second", "REGISTRATION"));
                Response third = customer.requireSuccess(customer.joinQueue("Third", "REGISTRATION"));
                assertEquals(10, third.getPayloadInt("estimatedWaitingTime"));

                Response called = staff.requireSuccess(staff.callNextToken(" REGISTRATION ", " COUNTER-1 "));
                assertEquals("A001", called.getPayloadString("calledToken"));
                assertEquals("REGISTRATION", called.getPayloadString("serviceId"));
                assertEquals("COUNTER-1", called.getPayloadString("counterId"));
                assertEquals(Set.of("serviceId", "counterId", "calledToken"), called.getPayload().keySet());
                Request received = server.getReceivedRequests().stream()
                        .filter(r -> r.getType() == RequestType.CALL_NEXT_TOKEN).findFirst().orElseThrow();
                assertEquals(received.getRequestId(), called.getRequestId());

                Response info = customer.requireSuccess(customer.requestTokenInfo("A001"));
                assertEquals("CALLED", info.getPayloadString("status"));
                assertEquals(0, info.getPayloadInt("position"));
                assertEquals(0, customer.requestQueuePosition("A001").getPayloadInt("position"));
                assertEquals(0, customer.requestEstimatedWaitingTime("A001").getPayloadInt("estimatedWaitingTime"));
                assertEquals(1, customer.requestQueuePosition("A002").getPayloadInt("position"));
                assertEquals(2, customer.requestQueuePosition("A003").getPayloadInt("position"));
                assertEquals(5, customer.requestEstimatedWaitingTime("A003").getPayloadInt("estimatedWaitingTime"));
                Response status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                assertEquals(2, status.getPayloadInt("waitingCount"));
                assertEquals("A001", status.getPayloadString("currentToken"));
                Response waiting = staff.requireSuccess(staff.requestWaitingQueue("REGISTRATION"));
                assertEquals(List.of("A002", "A003"), waiting.getPayload().get("waitingTokens"));
            }
        }
    }

    @Test
    void emptyAndBusyCounterErrorsDoNotBreakConnectionOrLoseTokens() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response empty = staff.callNextToken("REGISTRATION", "COUNTER-1");
                assertTrue(empty.isError());
                assertEquals("No waiting tokens for serviceId: REGISTRATION", empty.getMessage());
                assertEquals(server.getReceivedRequests().getFirst().getRequestId(), empty.getRequestId());

                manager.joinQueue("First", "REGISTRATION");
                manager.joinQueue("Second", "REGISTRATION");
                assertEquals("A001", staff.requireSuccess(staff.callNextToken(
                        "REGISTRATION", "COUNTER-1")).getPayloadString("calledToken"));
                Response busy = staff.callNextToken("REGISTRATION", "COUNTER-1");
                assertTrue(busy.isError());
                assertEquals("Counter COUNTER-1 is already assigned token: A001", busy.getMessage());
                assertTrue(busy.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().get(2).getRequestId(), busy.getRequestId());
                assertEquals(List.of("A002"), manager.getWaitingQueue("REGISTRATION").waitingTokens());

                Response recovered = staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-2"));
                assertEquals("A002", recovered.getPayloadString("calledToken"));
                assertNull(staff.getLastServerError());
            }
        }
    }

    @Test
    void splitCallResponsesRetainCorrelationAcrossConsecutiveCalls() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response first = staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));
                Response second = staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-2"));

                assertEquals("A001", first.getPayloadString("calledToken"));
                assertEquals("A002", second.getPayloadString("calledToken"));
                assertNotEquals(first.getRequestId(), second.getRequestId());
                assertEquals(server.getReceivedRequests().get(0).getRequestId(), first.getRequestId());
                assertEquals(server.getReceivedRequests().get(1).getRequestId(), second.getRequestId());
                assertEquals(0, manager.getQueueStatus("REGISTRATION").waitingCount());
                assertEquals("A002", manager.getQueueStatus("REGISTRATION").currentToken());
            }
        }
    }
}
