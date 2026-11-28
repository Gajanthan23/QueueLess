package com.queueless.server;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.common.MessageProtocol.ResponseStatus;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link NioServer}, {@link ClientHandler}, and {@link RequestHandler}.
 *
 * <h2>Test strategy</h2>
 * <p>Each test class uses a {@code @BeforeAll} fixture that starts the {@link NioServer} on
 * a fixed port in a background daemon thread. {@link NioTestClient} provides a plain blocking
 * TCP connection so test code stays simple and sequential.</p>
 *
 * <p>Tests cover:</p>
 * <ul>
 *   <li>PING / basic connectivity</li>
 *   <li>All 10 supported request types (customer + staff)</li>
 *   <li>Partial frame / multi-frame coalescing (TCP stream reassembly)</li>
 *   <li>Malformed JSON → server returns ERROR, does not crash</li>
 *   <li>Multiple sequential requests over one persistent connection</li>
 *   <li>Multiple concurrent clients (connection stress)</li>
 *   <li>Client disconnect: server cleans up and continues serving other clients</li>
 * </ul>
 *
 * @author Tharusha – Java NIO Central Server
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NioServerIntegrationTest {

    /** Port dedicated to these tests to avoid conflicts with a running production server. */
    private static final int TEST_PORT = 19090;

    private static NioServer server;
    private static Thread serverThread;

    // ─────────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────────

    @BeforeAll
    static void startServer() throws InterruptedException {
        server = new NioServer(TEST_PORT);
        serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException e) {
                // Expected when stop() closes the selector
            }
        }, "nio-server-test");
        serverThread.setDaemon(true);
        serverThread.start();

        // Wait for the server to actually begin listening
        waitForServerReady(TEST_PORT, 3_000);
    }

    @AfterAll
    static void stopServer() {
        server.stop();
        serverThread.interrupt();
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Connectivity & PING
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("Server starts and accepts a TCP connection")
    void serverAcceptsConnection() {
        assertDoesNotThrow(() -> {
            try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
                assertNotNull(client);
            }
        });
    }

    @Test
    @Order(2)
    @DisplayName("PING → PONG")
    void pingReturnsSuccess() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Response response = client.ping();
            assertAll(
                    () -> assertEquals(ResponseStatus.SUCCESS, response.getStatus()),
                    () -> assertEquals("PONG",                 response.getMessage())
            );
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Customer operations
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(3)
    @DisplayName("JOIN_QUEUE → SUCCESS with token payload")
    void joinQueueReturnsToken() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("customerName", "Test Student");
            payload.put("serviceId",    "REGISTRATION");

            Response response = client.sendRequest(new Request(RequestType.JOIN_QUEUE, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadString("tokenNumber"), "tokenNumber must be present");
            assertNotNull(response.getPayloadString("serviceId"),   "serviceId must be present");
        }
    }

    @Test
    @Order(4)
    @DisplayName("GET_TOKEN_INFO → SUCCESS with status field")
    void getTokenInfoReturnsStatus() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", "A001");

            Response response = client.sendRequest(new Request(RequestType.GET_TOKEN_INFO, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadString("status"));
        }
    }

    @Test
    @Order(5)
    @DisplayName("GET_QUEUE_POSITION → SUCCESS with position field")
    void getQueuePositionReturnsPosition() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", "A001");

            Response response = client.sendRequest(new Request(RequestType.GET_QUEUE_POSITION, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadInt("position"), "position must be present");
        }
    }

    @Test
    @Order(6)
    @DisplayName("GET_ESTIMATED_WAIT_TIME → SUCCESS with estimatedWaitingTime field")
    void getEstimatedWaitTimeReturnsMinutes() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", "A001");

            Response response = client.sendRequest(new Request(RequestType.GET_ESTIMATED_WAIT_TIME, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadInt("estimatedWaitingTime"), "estimatedWaitingTime must be present");
        }
    }

    @Test
    @Order(7)
    @DisplayName("GET_QUEUE_STATUS → SUCCESS with waitingCount field")
    void getQueueStatusReturnsWaitingCount() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("serviceId", "REGISTRATION");

            Response response = client.sendRequest(new Request(RequestType.GET_QUEUE_STATUS, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadInt("waitingCount"), "waitingCount must be present");
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Staff operations
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(8)
    @DisplayName("GET_WAITING_QUEUE → SUCCESS with waitingTokens field")
    void getWaitingQueueReturnsTokenList() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("serviceId", "REGISTRATION");

            Response response = client.sendRequest(new Request(RequestType.GET_WAITING_QUEUE, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayload().get("waitingTokens"), "waitingTokens must be present");
        }
    }

    @Test
    @Order(9)
    @DisplayName("CALL_NEXT_TOKEN → SUCCESS with calledToken field")
    void callNextTokenReturnsCalledToken() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("serviceId", "REGISTRATION");
            payload.put("counterId", "COUNTER-1");

            Response response = client.sendRequest(new Request(RequestType.CALL_NEXT_TOKEN, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertNotNull(response.getPayloadString("calledToken"), "calledToken must be present");
        }
    }

    @Test
    @Order(10)
    @DisplayName("MARK_TOKEN_SERVED → SUCCESS with tokenStatus SERVED")
    void markTokenServedReturnsServedStatus() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", "A001");
            payload.put("counterId",   "COUNTER-1");

            Response response = client.sendRequest(new Request(RequestType.MARK_TOKEN_SERVED, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertEquals("SERVED", response.getPayloadString("tokenStatus"));
        }
    }

    @Test
    @Order(11)
    @DisplayName("SKIP_TOKEN → SUCCESS with tokenStatus SKIPPED")
    void skipTokenReturnsSkippedStatus() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", "A001");
            payload.put("counterId",   "COUNTER-1");
            payload.put("reason",      "Customer absent");

            Response response = client.sendRequest(new Request(RequestType.SKIP_TOKEN, payload));

            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
            assertEquals("SKIPPED", response.getPayloadString("tokenStatus"));
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Protocol error handling
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(12)
    @DisplayName("Malformed JSON → server returns ERROR, does not crash")
    void malformedJsonReturnsError() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            // Send a broken JSON frame
            client.sendRaw("this is not json at all\n".getBytes(StandardCharsets.UTF_8));

            String rawResponse = client.readRawFrame();
            assertNotNull(rawResponse, "Server must respond even to malformed input");

            Response response = MessageProtocol.deserializeResponse(rawResponse);
            assertEquals(ResponseStatus.ERROR, response.getStatus(),
                    "Server must return ERROR for malformed JSON");

            // Server must still be alive — PING should work
            Response ping = client.ping();
            assertEquals(ResponseStatus.SUCCESS, ping.getStatus(), "Server must remain operational");
        }
    }

    @Test
    @Order(13)
    @DisplayName("Missing required payload field → ERROR response")
    void missingPayloadFieldReturnsError() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            // JOIN_QUEUE requires customerName AND serviceId — omit serviceId
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("customerName", "Missing Service");
            // serviceId deliberately omitted

            String requestJson = MessageProtocol.serializeRequest(
                    new Request(RequestType.JOIN_QUEUE, payload)
            );
            // Bypass client-side validation by sending raw JSON
            client.sendRaw((requestJson + "\n").getBytes(StandardCharsets.UTF_8));

            String rawResponse = client.readRawFrame();
            assertNotNull(rawResponse);
            Response response = MessageProtocol.deserializeResponse(rawResponse);
            assertEquals(ResponseStatus.ERROR, response.getStatus(),
                    "Missing payload field must result in ERROR");
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // TCP stream reassembly
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(14)
    @DisplayName("Multiple requests over one persistent connection")
    void multipleRequestsOnOneConnection() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            for (int i = 0; i < 5; i++) {
                Response pong = client.ping();
                assertEquals(ResponseStatus.SUCCESS, pong.getStatus(),
                        "Request #" + (i + 1) + " should succeed");
            }
        }
    }

    @Test
    @Order(15)
    @DisplayName("Partial frame: two frames arrive split across two sends")
    void partialFrameReassembly() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            String frame = MessageProtocol.serializeRequest(new Request(RequestType.PING, null)) + "\n";
            byte[] bytes = frame.getBytes(StandardCharsets.UTF_8);

            // Send first half, then second half — server must reassemble
            int mid = bytes.length / 2;
            byte[] firstHalf  = new byte[mid];
            byte[] secondHalf = new byte[bytes.length - mid];
            System.arraycopy(bytes, 0,   firstHalf,  0, mid);
            System.arraycopy(bytes, mid, secondHalf, 0, bytes.length - mid);

            client.sendRaw(firstHalf);
            Thread.sleep(50); // small gap to maximise chance of two separate TCP segments
            client.sendRaw(secondHalf);

            String rawResponse = client.readRawFrame();
            assertNotNull(rawResponse, "Server must handle partial frame and respond");
            Response response = MessageProtocol.deserializeResponse(rawResponse);
            assertEquals(ResponseStatus.SUCCESS, response.getStatus());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Test interrupted");
        }
    }

    @Test
    @Order(16)
    @DisplayName("Two frames coalesced in one send: server processes both")
    void coalescedFramesAreProcessed() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            // Build two separate PING frames and concatenate them into one write
            String frame1 = MessageProtocol.serializeRequest(new Request(RequestType.PING, null)) + "\n";
            String frame2 = MessageProtocol.serializeRequest(new Request(RequestType.PING, null)) + "\n";
            byte[] both = (frame1 + frame2).getBytes(StandardCharsets.UTF_8);

            client.sendRaw(both);

            Response r1 = MessageProtocol.deserializeResponse(client.readRawFrame());
            Response r2 = MessageProtocol.deserializeResponse(client.readRawFrame());

            assertEquals(ResponseStatus.SUCCESS, r1.getStatus(), "First coalesced frame must succeed");
            assertEquals(ResponseStatus.SUCCESS, r2.getStatus(), "Second coalesced frame must succeed");
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Concurrency / stress
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(17)
    @DisplayName("10 concurrent clients all receive correct responses")
    void concurrentClientsAllSucceed() throws InterruptedException {
        int numClients = 10;
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneLatch  = new CountDownLatch(numClients);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        ExecutorService pool = Executors.newFixedThreadPool(numClients);

        for (int i = 0; i < numClients; i++) {
            pool.submit(() -> {
                try {
                    startGate.await(); // All clients start at the same time
                    try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
                        Response response = client.ping();
                        if (response.getStatus() == ResponseStatus.SUCCESS) {
                            successCount.incrementAndGet();
                        } else {
                            failureCount.incrementAndGet();
                        }
                    }
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startGate.countDown(); // release all threads simultaneously
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "All clients should finish within 10 s");

        pool.shutdown();
        assertEquals(0, failureCount.get(),   "No client should fail");
        assertEquals(numClients, successCount.get(), "All clients should succeed");
    }

    @Test
    @Order(18)
    @DisplayName("Server connection count decrements after client disconnects")
    void connectionCountDecrementsOnDisconnect() throws Exception {
        // Wait for any prior test's closed sockets to be cleaned up by the selector
        waitForConnectionCount(0, 2_000);
        int beforeConnect = server.getConnectionCount();

        NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT);
        client.ping(); // ensure connection is fully registered

        waitForConnectionCount(beforeConnect + 1, 2_000);
        assertEquals(beforeConnect + 1, server.getConnectionCount(),
                "Connection count should increase after connect");

        client.close(); // disconnect
        waitForConnectionCount(beforeConnect, 2_000);
        assertEquals(beforeConnect, server.getConnectionCount(),
                "Connection count should return to its pre-connect value after disconnect");
    }

    private static void waitForConnectionCount(int expected, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (server.getConnectionCount() == expected) {
                return;
            }
            Thread.sleep(20);
        }
    }

    @Test
    @Order(19)
    @DisplayName("Request IDs are correctly echoed in every response")
    void requestIdIsEchoedCorrectly() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            Request request = new Request(RequestType.PING, null);
            Response response = client.sendRequest(request);
            assertEquals(request.getRequestId(), response.getRequestId(),
                    "Response requestId must match the request requestId");
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Utility
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Polls until the server port is accepting connections, or throws after {@code timeoutMs}.
     */
    private static void waitForServerReady(int port, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (java.net.Socket probe = new java.net.Socket()) {
                probe.connect(new java.net.InetSocketAddress("127.0.0.1", port), 100);
                return; // connected — server is ready
            } catch (IOException ignored) {
                Thread.sleep(50);
            }
        }
        throw new IllegalStateException("NIO test server did not start within " + timeoutMs + " ms");
    }
}

