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

/** Tests queue views through real loopback TCP; production NIO routing is still pending. */
class QueueViewsIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handleView(request, manager));
    }

    private Response handleView(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            String service = request.getPayloadString("serviceId");
            return switch (request.getType()) {
                case GET_QUEUE_STATUS -> Response.success(request.getRequestId(), "Queue status retrieved",
                        manager.getQueueStatus(service).toPayload());
                case GET_WAITING_QUEUE -> Response.success(request.getRequestId(), "Waiting queue retrieved",
                        manager.getWaitingQueue(service).toPayload());
                default -> Response.error(request.getRequestId(), "Unsupported operation in test server");
            };
        } catch (IllegalArgumentException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void emptyQueueResponsesPreserveNullCurrentTokenAndEmptyTokenList() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                Response status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                Response waiting = staff.requireSuccess(staff.requestWaitingQueue("REGISTRATION"));

                assertEquals("REGISTRATION", status.getPayloadString("serviceId"));
                assertEquals(0, status.getPayloadInt("waitingCount"));
                assertEquals(Set.of("serviceId", "waitingCount", "currentToken"), status.getPayload().keySet());
                assertNull(status.getPayload().get("currentToken"));
                assertEquals(0, waiting.getPayloadInt("waitingCount"));
                assertEquals(List.of(), waiting.getPayload().get("waitingTokens"));
                assertEquals(Set.of("serviceId", "waitingCount", "waitingTokens"), waiting.getPayload().keySet());
                assertEquals(server.getReceivedRequests().get(0).getRequestId(), status.getRequestId());
                assertEquals(server.getReceivedRequests().get(1).getRequestId(), waiting.getRequestId());
            }
        }
    }

    @Test
    void customersAndStaffSeeIndependentServiceCountsAndFifoLists() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                Response status = customer.requireSuccess(customer.requestQueueStatus(" REGISTRATION "));
                Response waiting = staff.requireSuccess(staff.requestWaitingQueue(" REGISTRATION "));
                Response cashier = staff.requireSuccess(staff.requestWaitingQueue("CASHIER"));

                assertEquals(2, status.getPayloadInt("waitingCount"));
                assertNull(status.getPayload().get("currentToken"));
                assertEquals("REGISTRATION", waiting.getPayloadString("serviceId"));
                assertEquals(2, waiting.getPayloadInt("waitingCount"));
                assertEquals(List.of("A001", "A002"), waiting.getPayload().get("waitingTokens"));
                assertEquals(1, cashier.getPayloadInt("waitingCount"));
                assertEquals(List.of("B001"), cashier.getPayload().get("waitingTokens"));
                assertEquals(RequestType.GET_QUEUE_STATUS, server.getReceivedRequests().get(0).getType());
                assertEquals(RequestType.GET_WAITING_QUEUE, server.getReceivedRequests().get(1).getType());
                assertEquals(server.getReceivedRequests().get(2).getRequestId(), cashier.getRequestId());
            }
        }
    }

    @Test
    void reconstructsBothViewResponsesSplitAcrossServerWrites() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                Response status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
                Response waiting = staff.requireSuccess(staff.requestWaitingQueue("REGISTRATION"));

                assertEquals(1, status.getPayloadInt("waitingCount"));
                assertNull(status.getPayload().get("currentToken"));
                assertEquals(List.of("A001"), waiting.getPayload().get("waitingTokens"));
            }
        }
    }

    @Test
    void unknownServiceReturnsCorrelatedErrorsAndBothConnectionsStayUsable() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient customer = new CustomerClient(server.getHost(), server.getPort());
                 StaffClient staff = new StaffClient(server.getHost(), server.getPort())) {
                customer.connect();
                staff.connect();
                Response statusError = customer.requestQueueStatus("UNKNOWN");
                Response waitingError = staff.requestWaitingQueue("UNKNOWN");

                assertTrue(statusError.isError());
                assertTrue(waitingError.isError());
                assertEquals("Unknown serviceId: UNKNOWN", statusError.getMessage());
                assertEquals("Unknown serviceId: UNKNOWN", waitingError.getMessage());
                assertTrue(statusError.getPayload().isEmpty());
                assertTrue(waitingError.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().get(0).getRequestId(), statusError.getRequestId());
                assertEquals(server.getReceivedRequests().get(1).getRequestId(), waitingError.getRequestId());

                assertTrue(customer.requestQueueStatus("REGISTRATION").isSuccess());
                assertTrue(staff.requestWaitingQueue("REGISTRATION").isSuccess());
                assertNull(customer.getLastServerError());
                assertNull(staff.getLastServerError());
            }
        }
    }
}
