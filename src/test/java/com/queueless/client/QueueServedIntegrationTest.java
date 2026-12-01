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

/** Real loopback TCP completion tests; production NIO routing is still pending. */
class QueueServedIntegrationTest {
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
                case GET_TOKEN_INFO -> manager.getTokenInfo(token).toPayload();
                case GET_QUEUE_POSITION -> Map.of("tokenNumber", token.trim(),
                        "position", manager.getQueuePosition(token));
                case GET_ESTIMATED_WAIT_TIME -> Map.of("tokenNumber", token.trim(),
                        "estimatedWaitingTime", manager.getEstimatedWaitingTime(token, service));
                case GET_QUEUE_STATUS -> manager.getQueueStatus(service).toPayload();
                default -> throw new IllegalArgumentException("Unsupported operation in test server");
            };
            return Response.success(request.getRequestId(), "Queue operation completed", payload);
        } catch (IllegalArgumentException | IllegalStateException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void staffCompletesTokenAndReusesCounterWhileCustomerSeesServedHistory() throws Exception {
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

                Response completed = staff.requireSuccess(staff.markTokenServed(" A001 ", " COUNTER-1 "));
                assertEquals("A001", completed.getPayloadString("tokenNumber"));
                assertEquals("COUNTER-1", completed.getPayloadString("counterId"));
                assertEquals("SERVED", completed.getPayloadString("tokenStatus"));
                assertEquals(Set.of("tokenNumber", "counterId", "tokenStatus"), completed.getPayload().keySet());
                Request received = server.getReceivedRequests().stream()
                        .filter(r -> r.getType() == RequestType.MARK_TOKEN_SERVED).findFirst().orElseThrow();
                assertEquals(received.getRequestId(), completed.getRequestId());

                Response info = customer.requireSuccess(customer.requestTokenInfo("A001"));
                assertEquals("SERVED", info.getPayloadString("status"));
                assertEquals(0, info.getPayloadInt("position"));
                assertEquals(0, customer.requestEstimatedWaitingTime("A001").getPayloadInt("estimatedWaitingTime"));
                Response status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                assertNull(status.getPayload().get("currentToken"));
                assertEquals(1, status.getPayloadInt("waitingCount"));
                assertEquals("A002", staff.requireSuccess(staff.callNextToken(
                        "REGISTRATION", "COUNTER-1")).getPayloadString("calledToken"));
                assertEquals("SERVED", customer.requestTokenInfo("A001").getPayloadString("status"));
            }
        }
    }

    @Test
    void invalidTransitionsAndWrongCounterReturnErrorsWithoutLosingAssignmentOrConnection() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response waiting = staff.markTokenServed("A002", "COUNTER-1");
                assertTrue(waiting.isError());
                assertEquals("Token A002 must be CALLED before marking served", waiting.getMessage());
                assertEquals(server.getReceivedRequests().get(0).getRequestId(), waiting.getRequestId());
                staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));

                Response wrongCounter = staff.markTokenServed("A001", "COUNTER-2");
                assertTrue(wrongCounter.isError());
                assertEquals("Token A001 is not assigned to counterId: COUNTER-2", wrongCounter.getMessage());
                assertEquals(server.getReceivedRequests().get(2).getRequestId(), wrongCounter.getRequestId());
                staff.requireSuccess(staff.markTokenServed("A001", "COUNTER-1"));

                Response duplicate = staff.markTokenServed("A001", "COUNTER-1");
                assertTrue(duplicate.isError());
                assertTrue(duplicate.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().get(4).getRequestId(), duplicate.getRequestId());
                assertEquals("A002", staff.requireSuccess(staff.callNextToken(
                        "REGISTRATION", "COUNTER-1")).getPayloadString("calledToken"));
                assertNull(staff.getLastServerError());
            }
        }
    }

    @Test
    void servedResponseSplitAcrossWritesPreservesPayloadAndCorrelation() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        manager.callNextToken("REGISTRATION", "COUNTER-1");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                staff.connect();
                Response response = staff.requireSuccess(staff.markTokenServed("A001", "COUNTER-1"));
                assertEquals("SERVED", response.getPayloadString("tokenStatus"));
                assertEquals("A001", response.getPayloadString("tokenNumber"));
                assertEquals(server.getReceivedRequests().getFirst().getRequestId(), response.getRequestId());
                assertNull(manager.getQueueStatus("REGISTRATION").currentToken());
            }
        }
    }
}
