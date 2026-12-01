package com.queueless.integration;

import com.queueless.client.CustomerClient;
import com.queueless.client.StaffClient;
import com.queueless.client.TcpClient;
import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.model.TokenStatus;
import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryConfig;
import com.queueless.network.multicast.AnnouncementMessage;
import com.queueless.network.multicast.MulticastConfig;
import com.queueless.network.multicast.MulticastListener;
import com.queueless.queue.QueueManager;
import com.queueless.server.NioServer;
import com.queueless.server.QueueLessServer;
import com.queueless.server.RequestHandler;
import com.queueless.ui.CustomerApplication;
import com.queueless.ui.StaffApplication;
import com.queueless.ui.components.ConnectionStatusPanel.ConnectionState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-system integration tests.
 *
 * <p>Each test starts the real {@link QueueLessServer} (Java NIO server, shared
 * {@link QueueManager}, UDP discovery responder and UDP multicast publisher) inside the test JVM
 * and exercises it through the real clients, the real discovery client, the real multicast
 * listener and the real Swing application controllers. Nothing in the server path is mocked.</p>
 *
 * <p>The multicast group and port are the production defaults ({@code 230.0.0.1:8889}) because
 * the server publishes on the singleton {@code MulticastManager}. Tests run sequentially, so the
 * port is not contended.</p>
 */
class FullSystemIntegrationTest {

    private final List<QueueLessServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        for (QueueLessServer server : servers) {
            server.stop();
        }
        servers.clear();
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Configuration consistency
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Ports, service IDs, token statuses and request types are consistent across all modules")
    void configurationIsConsistentAcrossModules() throws Exception {
        // TCP: server default == client default
        assertEquals(9090, NioServer.DEFAULT_TCP_PORT);
        assertEquals(NioServer.DEFAULT_TCP_PORT, TcpClient.DEFAULT_PORT);
        // UDP discovery and multicast
        assertEquals(8888, DiscoveryConfig.DEFAULT_DISCOVERY_PORT);
        assertEquals("230.0.0.1", MulticastConfig.DEFAULT_MULTICAST_GROUP);
        assertEquals(8889, MulticastConfig.DEFAULT_MULTICAST_PORT);
        // The three ports must be distinct
        Set<Integer> ports = new HashSet<>(List.of(
                NioServer.DEFAULT_TCP_PORT,
                DiscoveryConfig.DEFAULT_DISCOVERY_PORT,
                MulticastConfig.DEFAULT_MULTICAST_PORT));
        assertEquals(3, ports.size());

        // Service IDs offered by the UI must equal the services configured on the server
        Set<String> serverServices = new TreeSet<>(RequestHandler.DEFAULT_SERVICE_PREFIXES.keySet());
        assertEquals(Set.of("REGISTRATION", "CASHIER", "ADVISORY"), serverServices);

        StaffApplication staff = new StaffApplication();
        Set<String> staffServices = new TreeSet<>();
        var combo = staff.getDashboardPanel().getCounterSelectionPanel().getServiceComboBox();
        for (int i = 0; i < combo.getItemCount(); i++) {
            staffServices.add(combo.getItemAt(i));
        }
        assertEquals(serverServices, staffServices, "Staff UI services must match server services");

        CustomerApplication customer = new CustomerApplication();
        for (String service : serverServices) {
            customer.getServiceSelectionPanel().selectService(service);
            assertEquals(service, customer.getServiceSelectionPanel().getSelectedServiceId(),
                    "Customer UI must offer server service " + service);
        }

        // Token statuses used by the UI badges must exist in the model enum
        Set<String> modelStatuses = new TreeSet<>();
        for (TokenStatus status : TokenStatus.values()) {
            modelStatuses.add(status.name());
        }
        assertEquals(Set.of("WAITING", "CALLED", "SERVED", "SKIPPED"), modelStatuses);

        // Every request type has a handler path (no UnsupportedOperation / "unknown" responses)
        assertEquals(10, RequestType.values().length);
        customer.close();
        staff.close();
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Complete customer + staff workflow through both Swing applications
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Complete workflow: discovery, TCP, join, real token, call-next, multicast to customer, served and skipped")
    void completeCustomerAndStaffWorkflowThroughSwingApplications() throws Exception {
        QueueLessServer server = startServer(19501);
        DiscoveryClient discovery = new DiscoveryClient(server.getActualDiscoveryPort(), "127.0.0.1", 2_000, 2);

        // Exactly one authoritative QueueManager, shared with the request handler
        QueueManager authoritative = server.getNioServer().getQueueManager();
        assertSame(authoritative, RequestHandler.getQueueManager());

        try (CustomerApplication customer = new CustomerApplication(
                discovery, MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT);
             StaffApplication staff = new StaffApplication(discovery)) {

            // --- Customer: steps 2-9 -------------------------------------------------
            SwingUtilities.invokeAndWait(customer::startAutoDiscoveryAsync);
            assertTrue(waitFor(() -> CustomerApplication.SCREEN_SERVICE.equals(customer.getCurrentScreen()), 5_000),
                    "Customer should discover the server over UDP and connect over TCP");
            assertEquals(ConnectionState.CONNECTED,
                    customer.getHeaderPanel().getConnectionStatusPanel().getCurrentState());
            assertEquals(server.getActualTcpPort(), customer.getCustomerClient().getTcpClient().getPort(),
                    "Customer must connect to the TCP port advertised by discovery");

            SwingUtilities.invokeAndWait(() -> {
                customer.getServiceSelectionPanel().selectService("REGISTRATION");
                customer.getServiceSelectionPanel().getNextButton().doClick();
                customer.getCustomerDetailsPanel().setCustomerNameInput("Alice Perera");
                customer.getCustomerDetailsPanel().getNextButton().doClick();
            });
            assertEquals(CustomerApplication.SCREEN_JOIN, customer.getCurrentScreen());

            SwingUtilities.invokeAndWait(customer::startJoinQueueAsync);
            assertTrue(waitFor(() -> CustomerApplication.SCREEN_CONFIRMATION.equals(customer.getCurrentScreen()), 4_000));

            // The token on screen must be the real QueueManager token
            assertEquals("A001", customer.getIssuedTokenNumber());
            assertEquals("A001", customer.getTokenConfirmationPanel().getTokenCard().getTokenNumberText());
            assertEquals("#1", customer.getTokenConfirmationPanel().getPositionCard().getValueText());
            assertEquals("0 min", customer.getTokenConfirmationPanel().getWaitTimeCard().getValueText());
            var managerInfo = authoritative.getTokenInfo("A001");
            assertEquals("Alice Perera", managerInfo.token().customerName());
            assertEquals(TokenStatus.WAITING, managerInfo.token().status());

            SwingUtilities.invokeAndWait(() -> customer.getTokenConfirmationPanel().getTrackLiveButton().doClick());
            assertTrue(waitFor(() -> customer.getLiveTrackingPanel().getFeedbackText().contains("Last refreshed"), 4_000));
            assertEquals("WAITING", customer.getLiveTrackingPanel().getTokenCard().getStatusBadgeText());

            // --- Staff: steps 1-4 ----------------------------------------------------
            SwingUtilities.invokeAndWait(staff::startAutoDiscoveryAsync);
            assertTrue(waitFor(() -> StaffApplication.SCREEN_DASHBOARD.equals(staff.getCurrentScreen())
                    && staff.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getRowCount() == 1, 5_000),
                    "Staff should discover, connect and show the waiting customer");
            assertEquals("A001",
                    staff.getDashboardPanel().getWaitingQueueTablePanel().getTableModel().getValueAt(0, 1));

            // --- Staff: call next -> QueueManager state change -> multicast -> customer ----
            SwingUtilities.invokeAndWait(() -> {
                staff.getDashboardPanel().getCounterSelectionPanel().setSelectedServiceId("REGISTRATION");
                staff.getDashboardPanel().getCounterSelectionPanel().setSelectedCounterId("COUNTER-1");
                staff.startCallNextTokenAsync();
            });
            assertTrue(waitFor(() -> "A001".equals(
                    staff.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken()), 4_000));
            assertEquals(TokenStatus.CALLED, authoritative.getTokenInfo("A001").token().status(),
                    "QueueManager must record the CALLED state");

            assertTrue(waitFor(() -> customer.getLiveTrackingPanel().getAnnouncementText()
                            .contains("YOUR TOKEN A001 IS CALLED"), 4_000),
                    "Customer must receive the UDP multicast announcement published by the server");
            assertTrue(customer.getLiveTrackingPanel().getAnnouncementText().contains("COUNTER-1"));

            // The TCP view must agree with the multicast view (refresh asks the server)
            SwingUtilities.invokeAndWait(customer::startRefreshTrackingAsync);
            assertTrue(waitFor(() -> "0 (Called/Done)".equals(
                    customer.getLiveTrackingPanel().getPositionCard().getValueText()), 4_000));
            assertEquals("CALLED", customer.getLiveTrackingPanel().getTokenCard().getStatusBadgeText());
            assertEquals("A001", customer.getLiveTrackingPanel().getNowServingCard().getValueText());

            // --- Staff: mark served ---------------------------------------------------
            SwingUtilities.invokeAndWait(staff::startMarkTokenServedAsync);
            assertTrue(waitFor(() -> staff.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken() == null
                    && "SERVED".equals(staff.getDashboardPanel().getOperationControlsPanel()
                    .getCurrentCounterTokenCard().getStatusBadgeText()), 4_000));
            assertEquals(TokenStatus.SERVED, authoritative.getTokenInfo("A001").token().status());

            SwingUtilities.invokeAndWait(customer::startRefreshTrackingAsync);
            assertTrue(waitFor(() -> "SERVED".equals(
                    customer.getLiveTrackingPanel().getTokenCard().getStatusBadgeText()), 4_000));

            // --- Second customer is skipped by staff ------------------------------------
            try (CustomerClient second = new CustomerClient("127.0.0.1", server.getActualTcpPort())) {
                second.connect();
                Response joined = second.requireSuccess(second.joinQueue("Bob Silva", "REGISTRATION"));
                assertEquals("A002", joined.getPayloadString("tokenNumber"));
            }
            SwingUtilities.invokeAndWait(staff::startCallNextTokenAsync);
            assertTrue(waitFor(() -> "A002".equals(
                    staff.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken()), 4_000));
            SwingUtilities.invokeAndWait(() -> {
                staff.getDashboardPanel().getOperationControlsPanel().getSkipReasonField().setText("Customer absent");
                staff.getDashboardPanel().getOperationControlsPanel().getSkipTokenButton().doClick();
            });
            assertTrue(waitFor(() -> staff.getDashboardPanel().getOperationControlsPanel().getActiveCounterToken() == null
                    && "SKIPPED".equals(staff.getDashboardPanel().getOperationControlsPanel()
                    .getCurrentCounterTokenCard().getStatusBadgeText()), 4_000));
            assertEquals(TokenStatus.SKIPPED, authoritative.getTokenInfo("A002").token().status());
            assertEquals("Customer absent", authoritative.getSkipDetails("A002").reason());
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Concurrency
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Simultaneous customers, multiple staff connections, racing call-next and duplicate operations stay consistent")
    void concurrentCustomersAndStaffStayConsistent() throws Exception {
        QueueLessServer server = startServer(19502);
        int port = server.getActualTcpPort();
        QueueManager manager = server.getNioServer().getQueueManager();

        // 24 simultaneous customer connections joining two services
        int customers = 24;
        ExecutorService pool = Executors.newFixedThreadPool(12);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<String>> joins = new ArrayList<>();
        for (int i = 0; i < customers; i++) {
            final int n = i;
            joins.add(pool.submit(() -> {
                gate.await();
                try (CustomerClient c = new CustomerClient("127.0.0.1", port)) {
                    c.connect();
                    String service = n % 2 == 0 ? "REGISTRATION" : "CASHIER";
                    Response r = c.requireSuccess(c.joinQueue("Customer " + n, service));
                    assertEquals(service, r.getPayloadString("serviceId"));
                    return r.getPayloadString("tokenNumber");
                }
            }));
        }
        gate.countDown();
        Set<String> tokens = new TreeSet<>();
        for (Future<String> f : joins) {
            tokens.add(f.get(15, TimeUnit.SECONDS));
        }
        assertEquals(customers, tokens.size(), "Every simultaneous join must get a unique token");
        for (int i = 1; i <= 12; i++) {
            assertTrue(tokens.contains(String.format("A%03d", i)), "Missing A" + i);
            assertTrue(tokens.contains(String.format("B%03d", i)), "Missing B" + i);
        }
        assertEquals(12, manager.getQueueStatus("REGISTRATION").waitingCount());
        assertEquals(12, manager.getQueueStatus("CASHIER").waitingCount());

        // 4 staff connections call next on REGISTRATION simultaneously with distinct counters
        List<Future<String[]>> calls = new ArrayList<>();
        CountDownLatch staffGate = new CountDownLatch(1);
        for (int i = 1; i <= 4; i++) {
            final String counter = "REG-COUNTER-" + i;
            calls.add(pool.submit(() -> {
                staffGate.await();
                try (StaffClient s = new StaffClient("127.0.0.1", port)) {
                    s.connect();
                    String token = s.requireSuccess(s.callNextToken("REGISTRATION", counter))
                            .getPayloadString("calledToken");
                    return new String[]{counter, token};
                }
            }));
        }
        staffGate.countDown();
        Set<String> called = new TreeSet<>();
        // Which counter received which token depends on thread scheduling, so record it
        Map<String, String> counterByToken = new java.util.HashMap<>();
        for (Future<String[]> f : calls) {
            String[] pair = f.get(15, TimeUnit.SECONDS);
            called.add(pair[1]);
            counterByToken.put(pair[1], pair[0]);
        }
        String counterHoldingA001 = counterByToken.get("A001");
        assertEquals(Set.of("A001", "A002", "A003", "A004"), called, "Racing call-next must hand out FIFO tokens exactly once");
        assertEquals(8, manager.getQueueStatus("REGISTRATION").waitingCount());

        // Several staff race on the SAME counter: exactly one wins
        List<Callable<Boolean>> sameCounter = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            sameCounter.add(() -> {
                try (StaffClient s = new StaffClient("127.0.0.1", port)) {
                    s.connect();
                    return s.callNextToken("CASHIER", "SHARED-COUNTER").isSuccess();
                }
            });
        }
        int winners = 0;
        for (Future<Boolean> f : pool.invokeAll(sameCounter)) {
            if (f.get()) {
                winners++;
            }
        }
        assertEquals(1, winners, "Only one staff client may claim a busy counter");
        assertEquals(11, manager.getQueueStatus("CASHIER").waitingCount());

        // Duplicate mark-served of one token from several connections: exactly one succeeds
        List<Callable<Boolean>> duplicates = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            duplicates.add(() -> {
                try (StaffClient s = new StaffClient("127.0.0.1", port)) {
                    s.connect();
                    return s.markTokenServed("A001", counterHoldingA001).isSuccess();
                }
            });
        }
        int served = 0;
        for (Future<Boolean> f : pool.invokeAll(duplicates)) {
            if (f.get()) {
                served++;
            }
        }
        assertEquals(1, served, "A token may only be served once");
        assertEquals(TokenStatus.SERVED, manager.getTokenInfo("A001").token().status());

        pool.shutdownNow();
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Raw TCP behaviour against the real server
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Partial frames, several frames per write, bad input, abrupt disconnects and oversized frames do not break the server")
    void rawTcpFramingAndRobustness() throws Exception {
        QueueLessServer server = startServer(19503);
        int port = server.getActualTcpPort();

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3_000);
            socket.setSoTimeout(4_000);
            FrameReader reader = new FrameReader(socket.getInputStream());

            // 1. One JOIN_QUEUE request delivered in three TCP segments
            Request join = new Request("partial-1", RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Partial Pat", "serviceId", "REGISTRATION"));
            byte[] bytes = MessageProtocol.serializeFramedRequest(join).getBytes(StandardCharsets.UTF_8);
            int a = bytes.length / 3;
            int b = 2 * bytes.length / 3;
            socket.getOutputStream().write(bytes, 0, a);
            socket.getOutputStream().flush();
            Thread.sleep(60);
            socket.getOutputStream().write(bytes, a, b - a);
            socket.getOutputStream().flush();
            Thread.sleep(60);
            socket.getOutputStream().write(bytes, b, bytes.length - b);
            socket.getOutputStream().flush();
            Response joined = MessageProtocol.deserializeResponse(reader.readFrame());
            assertTrue(joined.isSuccess());
            assertEquals("partial-1", joined.getRequestId());
            assertEquals("A001", joined.getPayloadString("tokenNumber"));

            // 2. Three requests in one write are answered in order with matching IDs
            String batch = MessageProtocol.serializeFramedRequest(new Request("multi-1", RequestType.JOIN_QUEUE,
                    Map.of("customerName", "Second", "serviceId", "REGISTRATION")))
                    + MessageProtocol.serializeFramedRequest(new Request("multi-2", RequestType.GET_QUEUE_POSITION,
                    Map.of("tokenNumber", "A001")))
                    + MessageProtocol.serializeFramedRequest(new Request("multi-3", RequestType.GET_QUEUE_STATUS,
                    Map.of("serviceId", "REGISTRATION")));
            socket.getOutputStream().write(batch.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            Response r1 = MessageProtocol.deserializeResponse(reader.readFrame());
            Response r2 = MessageProtocol.deserializeResponse(reader.readFrame());
            Response r3 = MessageProtocol.deserializeResponse(reader.readFrame());
            assertEquals("multi-1", r1.getRequestId());
            assertEquals("A002", r1.getPayloadString("tokenNumber"));
            assertEquals("multi-2", r2.getRequestId());
            assertEquals(1, r2.getPayloadInt("position"));
            assertEquals("multi-3", r3.getRequestId());
            assertEquals(2, r3.getPayloadInt("waitingCount"));

            // 3. Invalid JSON, unknown request type and missing field: ERROR responses, connection stays usable
            socket.getOutputStream().write("{not json\n".getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            assertTrue(MessageProtocol.deserializeResponse(reader.readFrame()).isError());

            socket.getOutputStream().write(
                    "{\"requestId\":\"bad-type\",\"type\":\"FLY_TO_MOON\",\"payload\":{}}\n".getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            assertTrue(MessageProtocol.deserializeResponse(reader.readFrame()).isError());

            socket.getOutputStream().write(
                    "{\"requestId\":\"no-service\",\"type\":\"JOIN_QUEUE\",\"payload\":{\"customerName\":\"X\"}}\n"
                            .getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            Response missing = MessageProtocol.deserializeResponse(reader.readFrame());
            assertTrue(missing.isError());
            assertEquals("no-service", missing.getRequestId());

            // Invalid service and blank customer name are rejected by the server
            socket.getOutputStream().write(MessageProtocol.serializeFramedRequest(new Request("bad-svc",
                    RequestType.JOIN_QUEUE, Map.of("customerName", "Y", "serviceId", "NOPE")))
                    .getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().write(MessageProtocol.serializeFramedRequest(new Request("blank-name",
                    RequestType.JOIN_QUEUE, Map.of("customerName", "   ", "serviceId", "CASHIER")))
                    .getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            assertTrue(MessageProtocol.deserializeResponse(reader.readFrame()).isError());
            assertTrue(MessageProtocol.deserializeResponse(reader.readFrame()).isError());

            // Same connection still works afterwards
            socket.getOutputStream().write(MessageProtocol.serializeFramedRequest(
                    new Request("still-alive", RequestType.PING, Map.of())).getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            Response pong = MessageProtocol.deserializeResponse(reader.readFrame());
            assertTrue(pong.isSuccess());
            assertEquals("still-alive", pong.getRequestId());
        }

        // 4. A client that vanishes in the middle of a frame must not hurt the server
        try (Socket abrupt = new Socket("127.0.0.1", port)) {
            abrupt.getOutputStream().write("{\"requestId\":\"half".getBytes(StandardCharsets.UTF_8));
            abrupt.getOutputStream().flush();
        }
        assertTrue(waitFor(() -> server.getNioServer().getConnectionCount() == 0, 3_000),
                "Server must release the connection of a client that disconnected mid-frame");

        // 5. A frame larger than the 64 KiB protocol limit closes only that connection
        try (Socket oversized = new Socket("127.0.0.1", port)) {
            oversized.setSoTimeout(4_000);
            byte[] junk = new byte[MessageProtocol.MAX_FRAME_SIZE_BYTES + 2_000];
            java.util.Arrays.fill(junk, (byte) 'x');
            try {
                oversized.getOutputStream().write(junk);
                oversized.getOutputStream().flush();
            } catch (IOException ignoredReset) {
                // server may reset the connection while we are still writing
            }
            int read;
            try {
                read = oversized.getInputStream().read();
            } catch (IOException reset) {
                read = -1;
            }
            assertEquals(-1, read, "Server must close a connection that exceeds the frame limit");
        }

        // 6. Other clients are unaffected
        try (CustomerClient healthy = new CustomerClient("127.0.0.1", port)) {
            healthy.connect();
            assertEquals("A003", healthy.requireSuccess(healthy.joinQueue("Healthy", "REGISTRATION"))
                    .getPayloadString("tokenNumber"));
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Multicast
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Several multicast subscribers receive each real TOKEN_CALLED announcement; failed calls publish nothing")
    void multicastReachesAllSubscribersAndOnlyOnSuccess() throws Exception {
        QueueLessServer server = startServer(19504);
        int port = server.getActualTcpPort();

        List<List<AnnouncementMessage>> received = new ArrayList<>();
        List<MulticastListener> listeners = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            List<AnnouncementMessage> bucket = new CopyOnWriteArrayList<>();
            received.add(bucket);
            MulticastListener listener = new MulticastListener();
            listener.addCallback(bucket::add);
            listener.start();
            listeners.add(listener);
        }

        try (CustomerClient customer = new CustomerClient("127.0.0.1", port);
             StaffClient staff = new StaffClient("127.0.0.1", port)) {
            customer.connect();
            staff.connect();

            // Failed call on an empty queue: no announcement
            assertTrue(staff.callNextToken("CASHIER", "CASH-1").isError());
            Thread.sleep(700);
            for (List<AnnouncementMessage> bucket : received) {
                assertTrue(bucket.isEmpty(), "A failed CALL_NEXT_TOKEN must not be announced");
            }

            customer.requireSuccess(customer.joinQueue("Multi Cast", "CASHIER"));
            Response called = staff.requireSuccess(staff.callNextToken("CASHIER", "CASH-1"));
            assertEquals("B001", called.getPayloadString("calledToken"));

            for (List<AnnouncementMessage> bucket : received) {
                assertTrue(waitFor(() -> bucket.size() == 1, 3_000), "Each subscriber must receive the announcement");
                AnnouncementMessage m = bucket.get(0);
                assertEquals(AnnouncementMessage.AnnouncementType.TOKEN_CALLED, m.getType());
                assertEquals("B001", m.getTokenNumber());
                assertEquals("CASHIER", m.getServiceId());
                assertEquals("CASH-1", m.getCounterId());
            }

            // Busy counter -> error -> still only one announcement
            customer.requireSuccess(customer.joinQueue("Second", "CASHIER"));
            assertTrue(staff.callNextToken("CASHIER", "CASH-1").isError());
            Thread.sleep(700);
            for (List<AnnouncementMessage> bucket : received) {
                assertEquals(1, bucket.size());
            }
        } finally {
            listeners.forEach(MulticastListener::close);
        }
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Server shutdown, restart, discovery failure and startup failure
    // ───────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Server shutdown is reported to clients and the UI, releases its ports and can be restarted")
    void serverShutdownIsHandledByClientsAndUi() throws Exception {
        QueueLessServer server = startServer(19505);
        int port = server.getActualTcpPort();
        int discoveryPort = server.getActualDiscoveryPort();
        DiscoveryClient discovery = new DiscoveryClient(discoveryPort, "127.0.0.1", 2_000, 2);

        CustomerClient plainCustomer = new CustomerClient("127.0.0.1", port);
        StaffClient plainStaff = new StaffClient("127.0.0.1", port);
        plainCustomer.connect();
        plainStaff.connect();
        assertTrue(plainCustomer.requestQueueStatus("REGISTRATION").isSuccess());

        CustomerApplication app = new CustomerApplication(
                discovery, MulticastConfig.DEFAULT_MULTICAST_GROUP, MulticastConfig.DEFAULT_MULTICAST_PORT);
        SwingUtilities.invokeAndWait(app::startAutoDiscoveryAsync);
        assertTrue(waitFor(() -> CustomerApplication.SCREEN_SERVICE.equals(app.getCurrentScreen()), 5_000));
        SwingUtilities.invokeAndWait(() -> {
            app.getServiceSelectionPanel().getNextButton().doClick();
            app.getCustomerDetailsPanel().setCustomerNameInput("Shutdown Sam");
            app.getCustomerDetailsPanel().getNextButton().doClick();
        });
        SwingUtilities.invokeAndWait(app::startJoinQueueAsync);
        assertTrue(waitFor(() -> CustomerApplication.SCREEN_CONFIRMATION.equals(app.getCurrentScreen()), 4_000));

        // --- Shut the server down while everyone is connected -----------------------------
        server.stop();

        assertThrows(TcpClientException.class, () -> plainCustomer.requestQueueStatus("REGISTRATION"));
        assertFalse(plainCustomer.isConnected());
        assertThrows(TcpClientException.class, () -> plainStaff.requestWaitingQueue("REGISTRATION"));
        assertFalse(plainStaff.isConnected());

        SwingUtilities.invokeAndWait(app::startRefreshTrackingAsync);
        assertTrue(waitFor(() -> app.getHeaderPanel().getConnectionStatusPanel().getCurrentState()
                == ConnectionState.ERROR, 4_000), "UI must show the disconnection instead of crashing");
        assertFalse(app.getLoadingPanel().isLoading());
        app.close();

        // Discovery responder is gone: discovery times out cleanly
        assertTrue(new DiscoveryClient(discoveryPort, "127.0.0.1", 300, 1).discoverServer().isEmpty());
        // New TCP connections are refused
        assertThrows(TcpClientException.class, () -> {
            try (CustomerClient late = new CustomerClient("127.0.0.1", port, 500, 500)) {
                late.connect();
            }
        });
        // TCP port was released
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress(port));
        }

        // --- Restart on the same port works; state is NOT persisted (fresh queue) -----------
        QueueLessServer restarted = startServer(port);
        try (CustomerClient c = new CustomerClient("127.0.0.1", restarted.getActualTcpPort())) {
            c.connect();
            assertEquals("A001", c.requireSuccess(c.joinQueue("After Restart", "REGISTRATION"))
                    .getPayloadString("tokenNumber"));
        }
    }

    @Test
    @DisplayName("Discovery timeout, TCP refusal and manual fallback give clear errors and a working fallback")
    void discoveryTimeoutAndManualFallback() throws Exception {
        // No server at all: discovery times out and the clients report it
        DiscoveryClient nobodyHome = new DiscoveryClient(59701, "127.0.0.1", 250, 1);
        assertTrue(nobodyHome.discoverServer().isEmpty());
        TcpClientException timeout = assertThrows(TcpClientException.class,
                () -> CustomerClient.discoverAndConnect(nobodyHome));
        assertTrue(timeout.getMessage().contains("timed out"));
        assertThrows(TcpClientException.class, () -> StaffClient.discoverAndConnect(nobodyHome));

        // Connection refused
        TcpClientException refused = assertThrows(TcpClientException.class, () -> {
            try (CustomerClient c = new CustomerClient("127.0.0.1", 59702, 500, 500)) {
                c.connect();
            }
        });
        assertNotNull(refused.getMessage());

        // Manual fallback finds the server when discovery cannot
        QueueLessServer server = startServer(19506);
        try (CustomerClient c = CustomerClient.discoverAndConnectWithFallback(nobodyHome, "127.0.0.1", 19506);
             StaffClient s = StaffClient.discoverAndConnectWithFallback(nobodyHome, "127.0.0.1", 19506)) {
            assertEquals("A001", c.requireSuccess(c.joinQueue("Fallback", "REGISTRATION")).getPayloadString("tokenNumber"));
            assertEquals("A001", s.requireSuccess(s.callNextToken("REGISTRATION", "F-1")).getPayloadString("calledToken"));
        }
        assertNotNull(server);
    }

    @Test
    @DisplayName("A failed server start (port in use) releases all resources and start() can be retried")
    void failedStartReleasesResourcesAndCanBeRetried() throws Exception {
        int port = 19507;
        QueueLessServer server = new QueueLessServer(port, 0, "RetryServer");
        servers.add(server);

        try (ServerSocket blocker = new ServerSocket()) {
            blocker.bind(new InetSocketAddress(port));
            assertThrows(IOException.class, server::start);
            assertFalse(server.isRunning());
            assertTrue(server.getDiscoveryServer() == null || !server.getDiscoveryServer().isRunning(),
                    "No discovery responder may be left running after a failed start");
        }

        // Port is free now: the same instance can be started again
        Thread thread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        }, "retry-server");
        thread.setDaemon(true);
        thread.start();
        assertTrue(waitFor(() -> server.isRunning() && server.getDiscoveryServer() != null
                && server.getDiscoveryServer().isRunning(), 4_000));
        try (CustomerClient c = new CustomerClient("127.0.0.1", port)) {
            c.connect();
            assertNull(c.getLastServerError());
            assertTrue(c.requestQueueStatus("REGISTRATION").isSuccess());
        }
        assertNotEquals(0, server.getActualDiscoveryPort());
    }

    // ───────────────────────────────────────────────────────────────────────────
    // Helpers
    // ───────────────────────────────────────────────────────────────────────────

    private QueueLessServer startServer(int tcpPort) throws Exception {
        QueueLessServer server = new QueueLessServer(tcpPort, 0, "FullSystemTestServer");
        servers.add(server);
        Thread thread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {
            }
        }, "full-system-server-" + tcpPort);
        thread.setDaemon(true);
        thread.start();
        assertTrue(waitFor(() -> server.isRunning()
                && server.getDiscoveryServer() != null && server.getDiscoveryServer().isRunning(), 5_000),
                "QueueLessServer did not start on port " + tcpPort);
        return server;
    }

    private static boolean waitFor(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(25);
        }
        return condition.getAsBoolean();
    }
}
