package com.queueless.client;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.queue.QueueManager;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Real loopback TCP skip tests; production NIO routing is still pending. */
class QueueSkipIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handle(request, manager));
    }

    private Response handle(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            String token = request.getPayloadString("tokenNumber");
            String service = request.getPayloadString("serviceId");
            String counter = request.getPayloadString("counterId");
            Map<String, Object> payload = switch (request.getType()) {
                case JOIN_QUEUE -> manager.joinQueue(request.getPayloadString("customerName"), service).toPayload();
                case CALL_NEXT_TOKEN -> manager.callNextToken(service, counter).toPayload();
                case MARK_TOKEN_SERVED -> manager.markTokenServed(token, counter).toPayload();
                case SKIP_TOKEN -> manager.skipToken(token, counter, request.getPayloadString("reason")).toPayload();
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
    void staffSkipsWithReasonAndCustomerSeesSkippedHistoryAndReusableCounter() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                customer.requireSuccess(customer.joinQueue("First", "REGISTRATION"));
                customer.requireSuccess(customer.joinQueue("Second", "REGISTRATION"));
                staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));

                String reason = "Customer absent\nPlease call next";
                Response skipped = staff.requireSuccess(staff.skipToken(" A001 ", " COUNTER-1 ", " " + reason + " "));
                assertEquals("A001", skipped.getPayloadString("tokenNumber"));
                assertEquals("COUNTER-1", skipped.getPayloadString("counterId"));
                assertEquals("SKIPPED", skipped.getPayloadString("tokenStatus"));
                assertEquals(Set.of("tokenNumber", "counterId", "tokenStatus"), skipped.getPayload().keySet());
                Request received = server.getReceivedRequests().stream()
                        .filter(r -> r.getType() == RequestType.SKIP_TOKEN).findFirst().orElseThrow();
                assertEquals(received.getRequestId(), skipped.getRequestId());
                assertEquals(reason, received.getPayloadString("reason"));
                assertEquals(reason, manager.getSkipDetails("A001").reason());

                Response info = customer.requireSuccess(customer.requestTokenInfo("A001"));
                assertEquals("SKIPPED", info.getPayloadString("status"));
                assertEquals(0, info.getPayloadInt("position"));
                assertEquals(0, customer.requestQueuePosition("A001").getPayloadInt("position"));
                assertEquals(0, customer.requestEstimatedWaitingTime("A001").getPayloadInt("estimatedWaitingTime"));
                Response status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                assertNull(status.getPayload().get("currentToken"));
                assertEquals(1, status.getPayloadInt("waitingCount"));
                assertEquals("A002", staff.requireSuccess(staff.callNextToken(
                        "REGISTRATION", "COUNTER-1")).getPayloadString("calledToken"));
                assertEquals(reason, manager.getSkipDetails("A001").reason());
            }
        }
    }

    @Test
    void invalidTransitionsAndWrongCounterReturnCorrelatedErrorsWithoutBreakingConnection() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response waiting = staff.skipToken("A002", "COUNTER-1");
                assertTrue(waiting.isError());
                assertEquals("Token A002 must be CALLED before skipping", waiting.getMessage());
                assertEquals(server.getReceivedRequests().get(0).getRequestId(), waiting.getRequestId());
                staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));

                Response wrongCounter = staff.skipToken("A001", "COUNTER-2", "Invalid assignment");
                assertTrue(wrongCounter.isError());
                assertEquals("Token A001 is not assigned to counterId: COUNTER-2", wrongCounter.getMessage());
                assertEquals(server.getReceivedRequests().get(2).getRequestId(), wrongCounter.getRequestId());
                assertThrows(IllegalStateException.class, () -> manager.getSkipDetails("A001"));
                staff.requireSuccess(staff.skipToken("A001", "COUNTER-1"));
                assertNull(manager.getSkipDetails("A001").reason());

                Response duplicate = staff.skipToken("A001", "COUNTER-1", "Overwrite");
                assertTrue(duplicate.isError());
                assertTrue(duplicate.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().get(4).getRequestId(), duplicate.getRequestId());
                staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));
                staff.requireSuccess(staff.markTokenServed("A002", "COUNTER-1"));
                Response served = staff.skipToken("A002", "COUNTER-1");
                assertTrue(served.isError());
                assertEquals(server.getReceivedRequests().get(7).getRequestId(), served.getRequestId());
                assertEquals("Token A002 must be CALLED before skipping", served.getMessage());

                assertTrue(staff.requestQueueStatus("REGISTRATION").isSuccess());
                assertNull(staff.getLastServerError());
            }
        }
    }

    @Test
    void responseWithoutReasonSplitAcrossWritesRetainsPayloadAndCorrelation() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response response = staff.requireSuccess(staff.skipToken("A001", "COUNTER-1"));
                assertEquals("SKIPPED", response.getPayloadString("tokenStatus"));
                assertEquals(server.getReceivedRequests().getFirst().getRequestId(), response.getRequestId());
                assertNull(server.getReceivedRequests().getFirst().getPayloadString("reason"));
                assertNull(manager.getSkipDetails("A001").reason());
                assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
            }
        }
    }
}
