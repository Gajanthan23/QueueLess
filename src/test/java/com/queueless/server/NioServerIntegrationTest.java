package com.queueless.server;

import com.queueless.client.CustomerClient;
import com.queueless.client.StaffClient;
import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.common.MessageProtocol.ResponseStatus;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link NioServer}, {@link ClientHandler}, {@link RequestHandler},
 * and the integrated {@link com.queueless.queue.QueueManager} / {@link com.queueless.queue.QueueRequestHandler}.
 *
 * <h2>Test strategy</h2>
 * <p>Uses a {@code @BeforeAll} fixture that starts the {@link NioServer} on a dedicated test port
 * in a background daemon thread. Tests exercise all 10 protocol operations against the real
 * shared {@code QueueManager}, error states (empty queue, invalid service, unknown token,
 * repeated staff operations), TCP stream reassembly, and concurrent multi-client workloads.</p>
 *
 * @author Tharusha – Java NIO Central Server
 * @author Madhushan – Queue Management Integration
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
    // Customer operations (against real shared QueueManager)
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
            assertEquals("A001", response.getPayloadString("tokenNumber"));
            assertEquals("REGISTRATION", response.getPayloadString("serviceId"));
            assertEquals(1, response.getPayloadInt("position"));
            assertEquals(0, response.getPayloadInt("estimatedWaitingTime"));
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
            assertEquals("WAITING", response.getPayloadString("status"));
            assertEquals(1, response.getPayloadInt("position"));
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
            assertEquals(1, response.getPayloadInt("position"));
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
            assertEquals(0, response.getPayloadInt("estimatedWaitingTime"));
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
            assertEquals(1, response.getPayloadInt("waitingCount"));
            assertNull(response.getPayload().get("currentToken"));
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Staff operations (against real shared QueueManager)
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
            assertEquals(1, response.getPayloadInt("waitingCount"));
            assertEquals(List.of("A001"), response.getPayload().get("waitingTokens"));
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
            assertEquals("A001", response.getPayloadString("calledToken"));
            assertEquals("COUNTER-1", response.getPayloadString("counterId"));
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
            // Enqueue and call a second token (A002) so it is in CALLED state at COUNTER-1
            Response joined = client.sendRequest(new Request(
                    RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Absent Student", "serviceId", "REGISTRATION")
            ));
            assertEquals(ResponseStatus.SUCCESS, joined.getStatus());
            String tokenToSkip = joined.getPayloadString("tokenNumber");

            Response called = client.sendRequest(new Request(
                    RequestType.CALL_NEXT_TOKEN,
                    Map.of("serviceId", "REGISTRATION", "counterId", "COUNTER-1")
            ));
            assertEquals(ResponseStatus.SUCCESS, called.getStatus());
            assertEquals(tokenToSkip, called.getPayloadString("calledToken"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tokenNumber", tokenToSkip);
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
    @DisplayName("Missing required payload field → correlated ERROR response")
    void missingPayloadFieldReturnsError() throws IOException {
        try (NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT)) {
            // JOIN_QUEUE requires customerName AND serviceId — omit serviceId
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("customerName", "Missing Service");

            Request badRequest = new Request("missing-service-req-13", RequestType.JOIN_QUEUE, payload);
            String requestJson = MessageProtocol.serializeRequest(badRequest);
            // Bypass client-side validation by sending raw JSON
            client.sendRaw((requestJson + "\n").getBytes(StandardCharsets.UTF_8));

            String rawResponse = client.readRawFrame();
            assertNotNull(rawResponse);
            Response response = MessageProtocol.deserializeResponse(rawResponse);
            assertEquals(ResponseStatus.ERROR, response.getStatus(),
                    "Missing payload field must result in ERROR");
            assertEquals("missing-service-req-13", response.getRequestId(),
                    "Error response must preserve the request's requestId");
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
            Thread.sleep(50);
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
                    startGate.await();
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

        startGate.countDown();
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS), "All clients should finish within 10 s");

        pool.shutdown();
        assertEquals(0, failureCount.get(),   "No client should fail");
        assertEquals(numClients, successCount.get(), "All clients should succeed");
    }

    @Test
    @Order(18)
    @DisplayName("Server connection count decrements after client disconnects")
    void connectionCountDecrementsOnDisconnect() throws Exception {
        waitForConnectionCount(0, 2_000);
        int beforeConnect = server.getConnectionCount();

        NioTestClient client = new NioTestClient("127.0.0.1", TEST_PORT);
        client.ping();

        waitForConnectionCount(beforeConnect + 1, 2_000);
        assertEquals(beforeConnect + 1, server.getConnectionCount(),
                "Connection count should increase after connect");

        client.close();
        waitForConnectionCount(beforeConnect, 2_000);
        assertEquals(beforeConnect, server.getConnectionCount(),
                "Connection count should return to its pre-connect value after disconnect");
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
    // Real QueueManager domain validation & concurrency over NIO Server
    // ─────────────────────────────────────────────────────────────────────────────

    @Test
    @Order(20)
    @DisplayName("Empty queue, invalid service, unknown token, and repeated staff actions return ERROR responses")
    void domainErrorsReturnCorrelatedErrorsOverNio() {
        try (CustomerClient customer = new CustomerClient("127.0.0.1", TEST_PORT);
             StaffClient staff = new StaffClient("127.0.0.1", TEST_PORT)) {
            customer.connect();
            staff.connect();

            // 1. Empty queue: CALL_NEXT_TOKEN on empty REGISTRATION queue must return ERROR
            Response emptyQueueCall = staff.callNextToken("REGISTRATION", "COUNTER-EMPTY");
            assertTrue(emptyQueueCall.isError(), "Calling next token on empty queue must return ERROR");
            assertTrue(emptyQueueCall.getMessage().contains("No waiting tokens"));

            // 2. Invalid service: JOIN_QUEUE, GET_QUEUE_STATUS, GET_WAITING_QUEUE, CALL_NEXT_TOKEN
            Response invalidJoin = customer.joinQueue("Alice", "NON_EXISTENT_SERVICE");
            assertTrue(invalidJoin.isError(), "Joining unknown service must return ERROR");
            assertTrue(invalidJoin.getMessage().contains("Unknown serviceId"));

            Response invalidStatus = customer.requestQueueStatus("NON_EXISTENT_SERVICE");
            assertTrue(invalidStatus.isError());

            Response invalidWaiting = staff.requestWaitingQueue("NON_EXISTENT_SERVICE");
            assertTrue(invalidWaiting.isError());

            // 3. Unknown token: GET_TOKEN_INFO, GET_QUEUE_POSITION, GET_ESTIMATED_WAIT_TIME, MARK_TOKEN_SERVED, SKIP_TOKEN
            assertTrue(customer.requestTokenInfo("Z999").isError());
            assertTrue(customer.requestQueuePosition("Z999").isError());
            assertTrue(customer.requestEstimatedWaitingTime("Z999").isError());
            assertTrue(staff.markTokenServed("Z999", "COUNTER-1").isError());
            assertTrue(staff.skipToken("Z999", "COUNTER-1").isError());

            // 4. Repeated staff operations & busy counter enforcement
            Response join1 = customer.requireSuccess(customer.joinQueue("Customer 1", "CASHIER"));
            Response join2 = customer.requireSuccess(customer.joinQueue("Customer 2", "CASHIER"));
            String token1 = join1.getPayloadString("tokenNumber");
            String token2 = join2.getPayloadString("tokenNumber");

            // Call token1 to COUNTER-CASHIER-1
            Response call1 = staff.requireSuccess(staff.callNextToken("CASHIER", "COUNTER-CASHIER-1"));
            assertEquals(token1, call1.getPayloadString("calledToken"));

            // Repeated CALL_NEXT_TOKEN on same busy counter must fail
            Response busyCall = staff.callNextToken("CASHIER", "COUNTER-CASHIER-1");
            assertTrue(busyCall.isError(), "Busy counter must reject second callNextToken before completion");

            // Serving with wrong counter must fail
            Response wrongCounterServe = staff.markTokenServed(token1, "COUNTER-WRONG");
            assertTrue(wrongCounterServe.isError(), "Wrong counter must not mark token served");

            // Serving a WAITING token (token2) before it is called must fail
            Response uncalledServe = staff.markTokenServed(token2, "COUNTER-CASHIER-1");
            assertTrue(uncalledServe.isError(), "Uncalled WAITING token must not be marked served");

            // Valid markTokenServed releases COUNTER-CASHIER-1
            Response served1 = staff.requireSuccess(staff.markTokenServed(token1, "COUNTER-CASHIER-1"));
            assertEquals("SERVED", served1.getPayloadString("tokenStatus"));

            // Repeated markTokenServed or skipToken on already-served token1 must fail
            assertTrue(staff.markTokenServed(token1, "COUNTER-CASHIER-1").isError());
            assertTrue(staff.skipToken(token1, "COUNTER-CASHIER-1").isError());

            // Counter is now free to call token2 and skip it
            Response call2 = staff.requireSuccess(staff.callNextToken("CASHIER", "COUNTER-CASHIER-1"));
            assertEquals(token2, call2.getPayloadString("calledToken"));
            Response skipped2 = staff.requireSuccess(staff.skipToken(token2, "COUNTER-CASHIER-1", "No show"));
            assertEquals("SKIPPED", skipped2.getPayloadString("tokenStatus"));

            // Repeated skipToken or markTokenServed on already-skipped token2 must fail
            assertTrue(staff.skipToken(token2, "COUNTER-CASHIER-1").isError());
            assertTrue(staff.markTokenServed(token2, "COUNTER-CASHIER-1").isError());
        }
    }

    @Test
    @Order(21)
    @DisplayName("Concurrent customer joins and concurrent staff call-next operations over NIO share consistent queue state")
    void concurrentCustomerJoinsAndStaffCallNextOverNio() throws Exception {
        int customerCount = 16;
        ExecutorService joinPool = Executors.newFixedThreadPool(8);
        CountDownLatch joinStart = new CountDownLatch(1);
        List<Future<String>> joinFutures = new ArrayList<>();

        for (int i = 0; i < customerCount; i++) {
            final int idx = i;
            joinFutures.add(joinPool.submit(() -> {
                joinStart.await();
                try (CustomerClient customer = new CustomerClient("127.0.0.1", TEST_PORT)) {
                    customer.connect();
                    Response joined = customer.requireSuccess(
                            customer.joinQueue("ConcurrentCustomer-" + idx, "ADVISORY"));
                    String token = joined.getPayloadString("tokenNumber");
                    Response posResp = customer.requireSuccess(customer.requestQueuePosition(token));
                    assertTrue(posResp.getPayloadInt("position") >= 1);
                    return token;
                }
            }));
        }

        joinStart.countDown();
        Set<String> issuedTokens = ConcurrentHashMap.newKeySet();
        for (Future<String> future : joinFutures) {
            issuedTokens.add(future.get(10, TimeUnit.SECONDS));
        }
        joinPool.shutdown();
        assertTrue(joinPool.awaitTermination(10, TimeUnit.SECONDS));

        // All 16 customers must have received distinct C001..C016 tokens
        assertEquals(customerCount, issuedTokens.size(), "Each concurrent join must receive a unique token");

        // Now 4 staff counters concurrently call tokens from ADVISORY over separate TCP connections
        int staffCount = 4;
        ExecutorService staffPool = Executors.newFixedThreadPool(staffCount);
        CountDownLatch staffStart = new CountDownLatch(1);
        List<Future<String>> callFutures = new ArrayList<>();

        for (int i = 1; i <= staffCount; i++) {
            final String counterId = "ADVISORY-COUNTER-" + i;
            callFutures.add(staffPool.submit(() -> {
                staffStart.await();
                try (StaffClient staff = new StaffClient("127.0.0.1", TEST_PORT)) {
                    staff.connect();
                    Response called = staff.requireSuccess(staff.callNextToken("ADVISORY", counterId));
                    String calledToken = called.getPayloadString("calledToken");
                    staff.requireSuccess(staff.markTokenServed(calledToken, counterId));
                    return calledToken;
                }
            }));
        }

        staffStart.countDown();
        Set<String> calledTokens = ConcurrentHashMap.newKeySet();
        for (Future<String> future : callFutures) {
            calledTokens.add(future.get(10, TimeUnit.SECONDS));
        }
        staffPool.shutdown();
        assertTrue(staffPool.awaitTermination(10, TimeUnit.SECONDS));

        assertEquals(staffCount, calledTokens.size(), "Concurrent counters must receive distinct FIFO tokens");
        assertEquals(Set.of("C001", "C002", "C003", "C004"), calledTokens);

        // Remaining waiting count in ADVISORY must be 12 (16 - 4)
        try (CustomerClient observer = new CustomerClient("127.0.0.1", TEST_PORT)) {
            observer.connect();
            Response status = observer.requireSuccess(observer.requestQueueStatus("ADVISORY"));
            assertEquals(customerCount - staffCount, status.getPayloadInt("waitingCount"));
        }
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

    // ─────────────────────────────────────────────────────────────────────────────
    // Utility
    // ─────────────────────────────────────────────────────────────────────────────

    private static void waitForServerReady(int port, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (java.net.Socket probe = new java.net.Socket()) {
                probe.connect(new java.net.InetSocketAddress("127.0.0.1", port), 100);
                return;
            } catch (IOException ignored) {
                Thread.sleep(50);
            }
        }
        throw new IllegalStateException("NIO test server did not start within " + timeoutMs + " ms");
    }
}
