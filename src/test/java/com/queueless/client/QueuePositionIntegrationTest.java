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

/** Tests GET_QUEUE_POSITION over real loopback TCP using the test-only server. */
class QueuePositionIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handlePosition(request, manager));
    }

    private Response handlePosition(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            if (request.getType() != RequestType.GET_QUEUE_POSITION) {
                return Response.error(request.getRequestId(), "Unsupported operation in test server");
            }
            String tokenNumber = request.getPayloadString("tokenNumber");
            int position = manager.getQueuePosition(tokenNumber);
            return Response.success(request.getRequestId(), "Queue position retrieved",
                    Map.of("tokenNumber", tokenNumber.trim(), "position", position));
        } catch (IllegalArgumentException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void returnsFifoPositionsAcrossServicesWithoutChangingQueues() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Madhushan", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        var registrationBefore = manager.getWaitingTokens("REGISTRATION");
        var cashierBefore = manager.getWaitingTokens("CASHIER");

        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                String[] numbers = {"A001", " A002 ", "B001"};
                int[] expectedPositions = {1, 2, 1};
                for (int i = 0; i < numbers.length; i++) {
                    Response response = client.requireSuccess(client.requestQueuePosition(numbers[i]));
                    assertEquals(numbers[i].trim(), response.getPayloadString("tokenNumber"));
                    assertEquals(expectedPositions[i], response.getPayloadInt("position"));
                    assertEquals(Set.of("tokenNumber", "position"), response.getPayload().keySet());

                    Request received = server.getReceivedRequests().get(i);
                    assertEquals(RequestType.GET_QUEUE_POSITION, received.getType());
                    assertEquals(response.getRequestId(), received.getRequestId());
                }
            }
        }

        assertEquals(registrationBefore, manager.getWaitingTokens("REGISTRATION"));
        assertEquals(cashierBefore, manager.getWaitingTokens("CASHIER"));
        assertEquals("A003", manager.joinQueue("Later customer", "REGISTRATION").token().tokenNumber());
    }

    @Test
    void reconstructsPositionResponseSplitAcrossServerWrites() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response response = client.requireSuccess(client.requestQueuePosition("A002"));

                assertEquals("A002", response.getPayloadString("tokenNumber"));
                assertEquals(2, response.getPayloadInt("position"));
            }
        }
    }

    @Test
    void unknownTokenReturnsCorrelatedErrorAndConnectionStaysUsable() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response error = client.requestQueuePosition("A999");

                assertTrue(error.isError());
                assertEquals("Unknown tokenNumber: A999", error.getMessage());
                assertTrue(error.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().getFirst().getRequestId(), error.getRequestId());
                assertEquals(error.getMessage(), client.getLastServerError());

                Response recovered = client.requireSuccess(client.requestQueuePosition("A001"));
                assertEquals(1, recovered.getPayloadInt("position"));
                assertNull(client.getLastServerError());
            }
        }
    }
}
