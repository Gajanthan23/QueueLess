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

/** Real loopback TCP tests; routing is test-only until production NIO integration. */
class QueueWaitingTimeIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handleWaitingTime(request, manager));
    }

    private Response handleWaitingTime(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            if (request.getType() != RequestType.GET_ESTIMATED_WAIT_TIME) {
                return Response.error(request.getRequestId(), "Unsupported operation in test server");
            }
            String tokenNumber = request.getPayloadString("tokenNumber");
            int minutes = manager.getEstimatedWaitingTime(
                    tokenNumber, request.getPayloadString("serviceId"));
            return Response.success(request.getRequestId(), "Estimated waiting time retrieved",
                    Map.of("tokenNumber", tokenNumber.trim(), "estimatedWaitingTime", minutes));
        } catch (IllegalArgumentException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void returnsIntegerMinutesForBothClientOverloadsAcrossIndependentServices() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        manager.joinQueue("Third", "REGISTRATION");
        manager.joinQueue("Cashier customer", "CASHIER");
        var before = manager.getWaitingTokens("REGISTRATION");

        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response[] responses = {
                        client.requireSuccess(client.requestEstimatedWaitingTime("A001")),
                        client.requireSuccess(client.requestEstimatedWaitingTime(" A002 ", " REGISTRATION ")),
                        client.requireSuccess(client.requestEstimatedWaitingTime("A003")),
                        client.requireSuccess(client.requestEstimatedWaitingTime("B001", "CASHIER"))
                };
                String[] tokens = {"A001", "A002", "A003", "B001"};
                int[] expectedMinutes = {0, 5, 10, 0};
                for (int i = 0; i < responses.length; i++) {
                    Response response = responses[i];
                    assertEquals(tokens[i], response.getPayloadString("tokenNumber"));
                    assertEquals(expectedMinutes[i], response.getPayloadInt("estimatedWaitingTime"));
                    assertInstanceOf(Number.class, response.getPayload().get("estimatedWaitingTime"));
                    assertEquals(Set.of("tokenNumber", "estimatedWaitingTime"), response.getPayload().keySet());
                    Request received = server.getReceivedRequests().get(i);
                    assertEquals(RequestType.GET_ESTIMATED_WAIT_TIME, received.getType());
                    assertEquals(received.getRequestId(), response.getRequestId());
                }
            }
        }
        assertEquals(before, manager.getWaitingTokens("REGISTRATION"));
    }

    @Test
    void reconstructsWaitingTimeResponseSplitAcrossWrites() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response response = client.requireSuccess(client.requestEstimatedWaitingTime("A002"));
                assertEquals("A002", response.getPayloadString("tokenNumber"));
                assertEquals(5, response.getPayloadInt("estimatedWaitingTime"));
            }
        }
    }

    @Test
    void tokenAndServiceErrorsKeepCorrelationAndConnectionUsable() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response unknown = client.requestEstimatedWaitingTime("A999");
                Response mismatch = client.requestEstimatedWaitingTime("A001", "CASHIER");
                Response unknownService = client.requestEstimatedWaitingTime("A001", "UNKNOWN");
                Response[] errors = {unknown, mismatch, unknownService};
                for (int i = 0; i < errors.length; i++) {
                    assertTrue(errors[i].isError());
                    assertTrue(errors[i].getPayload().isEmpty());
                    assertEquals(server.getReceivedRequests().get(i).getRequestId(), errors[i].getRequestId());
                }
                assertEquals("Unknown tokenNumber: A999", unknown.getMessage());
                assertEquals("Token A001 does not belong to serviceId: CASHIER", mismatch.getMessage());
                assertEquals("Unknown serviceId: UNKNOWN", unknownService.getMessage());

                Response recovered = client.requireSuccess(
                        client.requestEstimatedWaitingTime("A001", "REGISTRATION"));
                assertEquals(0, recovered.getPayloadInt("estimatedWaitingTime"));
                assertNull(client.getLastServerError());
            }
        }
    }

    @Test
    void serviceOnlyAndBlankOptionalServiceCannotBypassQueueValidation() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (TcpClient client = new TcpClient(server.getHost(), server.getPort())) {
                client.connect();
                // Existing shared validation accepts service-only requests; the
                // queue API still requires an issued token for token-specific estimates.
                Response missingToken = client.sendRequest(new Request("wait-missing-token",
                        RequestType.GET_ESTIMATED_WAIT_TIME, Map.of("serviceId", "REGISTRATION")));
                assertTrue(missingToken.isError());
                assertEquals("wait-missing-token", missingToken.getRequestId());
                assertEquals("tokenNumber cannot be null or blank", missingToken.getMessage());

                Response blankService = client.sendRequest(new Request("wait-blank-service",
                        RequestType.GET_ESTIMATED_WAIT_TIME, Map.of("tokenNumber", "A001", "serviceId", " ")));
                assertTrue(blankService.isError());
                assertEquals("wait-blank-service", blankService.getRequestId());
                assertEquals("serviceId cannot be null or blank", blankService.getMessage());

                Response valid = client.sendRequest(new Request("wait-valid",
                        RequestType.GET_ESTIMATED_WAIT_TIME, Map.of("tokenNumber", "A001")));
                assertTrue(valid.isSuccess());
                assertEquals(0, valid.getPayloadInt("estimatedWaitingTime"));
            }
        }
    }
}
