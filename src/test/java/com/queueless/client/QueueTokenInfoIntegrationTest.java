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

/**
 * Real loopback TCP tests connecting the existing client and test-only server to
 * the queue engine. The production NIO server is not implemented by these tests.
 */
class QueueTokenInfoIntegrationTest {
    private void connectQueueEngine(MockTcpServer server, QueueManager manager) {
        server.setRequestHandler(request -> handle(request, manager));
    }

    private Response handle(Request request, QueueManager manager) {
        try {
            MessageProtocol.validateRequestPayload(request);
            return switch (request.getType()) {
                case JOIN_QUEUE -> Response.success(request.getRequestId(), "Successfully joined queue",
                        manager.joinQueue(request.getPayloadString("customerName"),
                                request.getPayloadString("serviceId")).toPayload());
                case GET_TOKEN_INFO -> Response.success(request.getRequestId(), "Token info retrieved",
                        manager.getTokenInfo(request.getPayloadString("tokenNumber")).toPayload());
                default -> Response.error(request.getRequestId(), "Unsupported operation in test server");
            };
        } catch (IllegalArgumentException | MessageProtocol.ProtocolException ex) {
            return Response.error(request.getRequestId(), ex.getMessage());
        }
    }

    @Test
    void customerCanJoinAndRetrieveQueueEngineTokenOverTcp() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response joined = client.requireSuccess(client.joinQueue("Madhushan", "REGISTRATION"));
                Response info = client.requireSuccess(
                        client.requestTokenInfo(joined.getPayloadString("tokenNumber")));

                assertEquals("A001", info.getPayloadString("tokenNumber"));
                assertEquals("REGISTRATION", info.getPayloadString("serviceId"));
                assertEquals("WAITING", info.getPayloadString("status"));
                assertEquals(1, info.getPayloadInt("position"));
                assertEquals(Set.of("tokenNumber", "serviceId", "status", "position"), info.getPayload().keySet());
                Request received = server.getReceivedRequests().get(1);
                assertEquals(RequestType.GET_TOKEN_INFO, received.getType());
                assertEquals(info.getRequestId(), received.getRequestId());
            }
        }
    }

    @Test
    void tokenInfoWorksWhenServerSplitsResponseAcrossWrites() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("First", "REGISTRATION");
        manager.joinQueue("Second", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            server.setSplitResponseIntoChunks(true);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response info = client.requireSuccess(client.requestTokenInfo("A002"));

                assertEquals(2, info.getPayloadInt("position"));
                assertEquals("A002", info.getPayloadString("tokenNumber"));
                assertEquals("WAITING", info.getPayloadString("status"));
            }
        }
    }

    @Test
    void unknownTokenReturnsCorrelatedErrorAndConnectionRemainsUsable() throws Exception {
        QueueManager manager = new QueueManager(Map.of("REGISTRATION", "A"), 5);
        manager.joinQueue("Madhushan", "REGISTRATION");
        try (MockTcpServer server = new MockTcpServer()) {
            connectQueueEngine(server, manager);
            try (CustomerClient client = new CustomerClient(server.getHost(), server.getPort())) {
                client.connect();
                Response error = client.requestTokenInfo("A999");

                assertTrue(error.isError());
                assertEquals("Unknown tokenNumber: A999", error.getMessage());
                assertTrue(error.getPayload().isEmpty());
                assertEquals(server.getReceivedRequests().getFirst().getRequestId(), error.getRequestId());
                assertEquals(error.getMessage(), client.getLastServerError());

                assertTrue(client.requestTokenInfo("A001").isSuccess());
                assertNull(client.getLastServerError());
            }
        }
    }
}
