package com.queueless.client;

import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.common.MessageProtocol.ResponseStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for {@link TcpClient}, {@link CustomerClient}, and {@link StaffClient}
 * using a local {@link MockTcpServer}.
 */
class TcpClientIntegrationTest {

    private MockTcpServer mockServer;

    @BeforeEach
    void setUpServer() throws IOException {
        mockServer = new MockTcpServer();
    }

    @AfterEach
    void tearDownServer() {
        if (mockServer != null) {
            mockServer.close();
        }
    }

    @Test
    @DisplayName("TCP client connects and closes cleanly")
    void shouldConnectAndCloseCleanly() {
        try (TcpClient client = new TcpClient(mockServer.getHost(), mockServer.getPort())) {
            assertFalse(client.isConnected());
            client.connect();
            assertTrue(client.isConnected());
        }
    }

    @Test
    @DisplayName("TCP connection refusal throws TcpClientException")
    void shouldFailWhenConnectionIsRefused() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        try (TcpClient client = new TcpClient("127.0.0.1", closedPort, 1000, 1000)) {
            assertThrows(TcpClientException.class, client::connect);
            assertFalse(client.isConnected());
        }
    }

    @Test
    @DisplayName("TCP client sends and receives multiple messages over one connection")
    void shouldSendAndReceiveMultipleMessagesOverSingleConnection() {
        try (TcpClient client = new TcpClient(mockServer.getHost(), mockServer.getPort())) {
            client.connect();

            Response pingResp = client.sendRequest(new Request("req-1", RequestType.PING, Map.of()));
            assertTrue(pingResp.isSuccess());
            assertEquals("PONG", pingResp.getMessage());

            Response joinResp = client.sendRequest(new Request(
                    "req-2",
                    RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Gajanthan", "serviceId", "REGISTRATION")
            ));
            assertTrue(joinResp.isSuccess());
            assertEquals("A025", joinResp.getPayloadString("tokenNumber"));

            Response posResp = client.sendRequest(new Request(
                    "req-3",
                    RequestType.GET_QUEUE_POSITION,
                    Map.of("tokenNumber", "A025")
            ));
            assertTrue(posResp.isSuccess());
            assertEquals(3, posResp.getPayloadInt("position"));

            assertEquals(3, mockServer.getReceivedRequests().size());
        }
    }

    @Test
    @DisplayName("TCP client reassembles partial response frames split across multiple TCP writes")
    void shouldReassemblePartialResponseFramesOverTcp() {
        mockServer.setSplitResponseIntoChunks(true);

        try (CustomerClient customerClient = new CustomerClient(mockServer.getHost(), mockServer.getPort())) {
            customerClient.connect();
            Response response = customerClient.joinQueue("Test Customer", "REGISTRATION");

            assertTrue(response.isSuccess());
            assertEquals("A025", response.getPayloadString("tokenNumber"));
            assertEquals(5, response.getPayloadInt("position"));
            assertEquals(20, response.getPayloadInt("estimatedWaitingTime"));
        }
    }

    @Test
    @DisplayName("Server disconnection mid-request throws TcpClientException and closes client")
    void shouldHandleUnexpectedServerDisconnection() {
        mockServer.setDisconnectImmediatelyOnRequest(true);

        try (CustomerClient customerClient = new CustomerClient(mockServer.getHost(), mockServer.getPort())) {
            customerClient.connect();
            assertTrue(customerClient.isConnected());

            assertThrows(TcpClientException.class, () ->
                    customerClient.joinQueue("Test Customer", "REGISTRATION"));
            assertFalse(customerClient.isConnected());
        }
    }

    @Test
    @DisplayName("Socket read timeout throws TcpClientException when server does not respond in time")
    void shouldHandleReadTimeout() {
        mockServer.setResponseDelayMs(600);

        try (CustomerClient customerClient = new CustomerClient(
                mockServer.getHost(),
                mockServer.getPort(),
                1000,
                150
        )) {
            customerClient.connect();
            assertThrows(TcpClientException.class, () ->
                    customerClient.requestQueueStatus("REGISTRATION"));
        }
    }

    @Test
    @DisplayName("CustomerClient performs join-queue, token-info, queue-position, wait-time, and status requests")
    void shouldPerformAllCustomerClientOperations() {
        try (CustomerClient customer = new CustomerClient(mockServer.getHost(), mockServer.getPort())) {
            customer.connect();

            Response joinResp = customer.joinQueue("Alice Perera", "REGISTRATION");
            assertTrue(joinResp.isSuccess());
            assertEquals("A025", joinResp.getPayloadString("tokenNumber"));
            assertEquals(5, joinResp.getPayloadInt("position"));
            assertEquals(20, joinResp.getPayloadInt("estimatedWaitingTime"));

            Response infoResp = customer.requestTokenInfo("A025");
            assertTrue(infoResp.isSuccess());
            assertEquals("WAITING", infoResp.getPayloadString("status"));

            Response posResp = customer.requestQueuePosition("A025");
            assertTrue(posResp.isSuccess());
            assertEquals(3, posResp.getPayloadInt("position"));

            Response waitResp = customer.requestEstimatedWaitingTime("A025");
            assertTrue(waitResp.isSuccess());
            assertEquals(12, waitResp.getPayloadInt("estimatedWaitingTime"));

            Response statusResp = customer.requestQueueStatus("REGISTRATION");
            assertTrue(statusResp.isSuccess());
            assertEquals(4, statusResp.getPayloadInt("waitingCount"));
            assertEquals("A021", statusResp.getPayloadString("currentToken"));
            assertNull(customer.getLastServerError());
        }
    }

    @Test
    @DisplayName("StaffClient performs waiting-queue, call-next, mark-served, skip-token, and status requests")
    void shouldPerformAllStaffClientOperations() {
        try (StaffClient staff = new StaffClient(mockServer.getHost(), mockServer.getPort())) {
            staff.connect();

            Response waitingResp = staff.requestWaitingQueue("REGISTRATION");
            assertTrue(waitingResp.isSuccess());
            assertEquals(3, waitingResp.getPayloadInt("waitingCount"));
            assertEquals(List.of("A023", "A024", "A025"), waitingResp.getPayload().get("waitingTokens"));

            Response callNextResp = staff.callNextToken("REGISTRATION", "COUNTER-1");
            assertTrue(callNextResp.isSuccess());
            assertEquals("A023", callNextResp.getPayloadString("calledToken"));

            Response markServedResp = staff.markTokenServed("A023", "COUNTER-1");
            assertTrue(markServedResp.isSuccess());
            assertEquals("SERVED", markServedResp.getPayloadString("tokenStatus"));

            Response skipResp = staff.skipToken("A024", "COUNTER-1", "Customer not present");
            assertTrue(skipResp.isSuccess());
            assertEquals("SKIPPED", skipResp.getPayloadString("tokenStatus"));

            Response statusResp = staff.requestQueueStatus("REGISTRATION");
            assertTrue(statusResp.isSuccess());
            assertEquals(4, statusResp.getPayloadInt("waitingCount"));
            assertNull(staff.getLastServerError());
        }
    }

    @Test
    @DisplayName("CustomerClient and StaffClient record and handle server ERROR responses")
    void shouldHandleServerErrorsInCustomerAndStaffClients() {
        mockServer.setRequestHandler(req ->
                Response.error(req.getRequestId(), "Queue is closed for service REGISTRATION"));

        try (CustomerClient customer = new CustomerClient(mockServer.getHost(), mockServer.getPort());
             StaffClient staff = new StaffClient(mockServer.getHost(), mockServer.getPort())) {

            customer.connect();
            Response customerError = customer.joinQueue("Bob", "REGISTRATION");
            assertEquals(ResponseStatus.ERROR, customerError.getStatus());
            assertTrue(customerError.isError());
            assertEquals("Queue is closed for service REGISTRATION", customer.getLastServerError());
            assertThrows(TcpClientException.class, () -> customer.requireSuccess(customerError));

            staff.connect();
            Response staffError = staff.callNextToken("REGISTRATION", "COUNTER-1");
            assertEquals(ResponseStatus.ERROR, staffError.getStatus());
            assertTrue(staffError.isError());
            assertNotNull(staff.getLastServerError());
            assertThrows(TcpClientException.class, () -> staff.requireSuccess(staffError));
        }
    }
}
