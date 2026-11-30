package com.queueless.network.discovery;

import com.queueless.client.CustomerClient;
import com.queueless.client.StaffClient;
import com.queueless.client.TcpClient.TcpClientException;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.server.NioServer;
import com.queueless.server.QueueLessServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end integration tests verifying the full workflow from UDP Broadcast
 * server discovery ({@link DiscoveryServer} / {@link DiscoveryClient}) to
 * establishing live TCP connections with {@link CustomerClient} and {@link StaffClient}
 * against {@link QueueLessServer} and {@link NioServer}.
 */
class DiscoveryToTcpConnectionIntegrationTest {

    @Test
    @DisplayName("QueueLessServer advertises actual bound TCP port and connects CustomerClient and StaffClient via UDP discovery")
    void shouldDiscoverQueueLessServerAndConnectCustomerAndStaffClients() throws Exception {
        int customTcpPort = 19290;
        try (QueueLessServer centralServer = new QueueLessServer(customTcpPort, 0, "IntegratedCentralServer")) {
            Thread serverThread = new Thread(() -> {
                try {
                    centralServer.start();
                } catch (IOException ignored) {
                }
            }, "queueless-central-server-test");
            serverThread.setDaemon(true);
            serverThread.start();

            waitForServerRunning(centralServer, 3_000);

            // Verify DiscoveryServer is running and advertising the exact bound TCP port
            assertNotNull(centralServer.getDiscoveryServer());
            assertTrue(centralServer.getDiscoveryServer().isRunning());
            assertEquals(customTcpPort, centralServer.getActualTcpPort());
            assertEquals(customTcpPort, centralServer.getDiscoveryServer().getActualTcpPort());

            // Verify duplicate start() is rejected to prevent duplicate discovery responders
            assertThrows(IllegalStateException.class, centralServer::start);

            int boundDiscoveryPort = centralServer.getActualDiscoveryPort();
            DiscoveryClient discoveryClient = new DiscoveryClient(boundDiscoveryPort, "127.0.0.1", 2_000, 2);

            // Connect CustomerClient and StaffClient purely via UDP Discovery (no hardcoded TCP port)
            try (CustomerClient customer = CustomerClient.discoverAndConnect(discoveryClient);
                 StaffClient staff = StaffClient.discoverAndConnect(discoveryClient)) {

                assertTrue(customer.isConnected());
                assertTrue(staff.isConnected());
                assertEquals(customTcpPort, customer.getTcpClient().getPort());
                assertEquals(customTcpPort, staff.getTcpClient().getPort());

                Response joinResp = customer.requireSuccess(customer.joinQueue("Umesha", "REGISTRATION"));
                String tokenNumber = joinResp.getPayloadString("tokenNumber");
                assertEquals("A001", tokenNumber);

                Response callResp = staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));
                assertEquals("A001", callResp.getPayloadString("calledToken"));

                Response servedResp = staff.requireSuccess(staff.markTokenServed("A001", "COUNTER-1"));
                assertEquals("SERVED", servedResp.getPayloadString("tokenStatus"));
            }

            // Stopping QueueLessServer must stop DiscoveryServer cleanly
            centralServer.stop();
            assertFalse(centralServer.getDiscoveryServer().isRunning());
        }
    }

    @Test
    @DisplayName("discoverAndConnect throws TcpClientException on discovery timeout when no server is available")
    void shouldFailOnDiscoveryTimeoutWhenNoServerAvailable() {
        int unusedDiscoveryPort = 59444;
        DiscoveryClient discoveryClient = new DiscoveryClient(unusedDiscoveryPort, "127.0.0.1", 250, 1);

        assertThrows(TcpClientException.class, () -> CustomerClient.discoverAndConnect(discoveryClient));
        assertThrows(TcpClientException.class, () -> StaffClient.discoverAndConnect(discoveryClient));
    }

    @Test
    @DisplayName("discoverAndConnectWithFallback connects to manual fallback host and port when discovery times out")
    void shouldConnectUsingManualFallbackWhenDiscoveryTimesOut() throws Exception {
        int fallbackTcpPort = 19291;
        NioServer nioServer = new NioServer(fallbackTcpPort);
        Thread nioThread = new Thread(() -> {
            try {
                nioServer.start();
            } catch (IOException ignored) {
            }
        }, "fallback-nio-server");
        nioThread.setDaemon(true);
        nioThread.start();
        waitForNioServerRunning(nioServer, 3_000);

        try {
            // Point DiscoveryClient to an unused UDP port so UDP discovery times out
            int unusedDiscoveryPort = 59445;
            DiscoveryClient discoveryClient = new DiscoveryClient(unusedDiscoveryPort, "127.0.0.1", 200, 1);

            try (CustomerClient customer = CustomerClient.discoverAndConnectWithFallback(
                    discoveryClient, "127.0.0.1", fallbackTcpPort);
                 StaffClient staff = StaffClient.discoverAndConnectWithFallback(
                         discoveryClient, "127.0.0.1", fallbackTcpPort)) {

                assertTrue(customer.isConnected());
                assertTrue(staff.isConnected());
                assertEquals(fallbackTcpPort, customer.getTcpClient().getPort());
                assertEquals(fallbackTcpPort, staff.getTcpClient().getPort());

                Response joined = customer.requireSuccess(customer.joinQueue("Fallback User", "CASHIER"));
                assertEquals("B001", joined.getPayloadString("tokenNumber"));

                Response status = staff.requireSuccess(staff.requestQueueStatus("CASHIER"));
                assertEquals(1, status.getPayloadInt("waitingCount"));
            }
        } finally {
            nioServer.stop();
        }
    }

    @Test
    @DisplayName("Invalid discovery response from rogue UDP responder is rejected and causes clean timeout")
    void shouldRejectInvalidDiscoveryResponseFromRogueResponder() throws Exception {
        AtomicBoolean rogueRunning = new AtomicBoolean(true);
        try (DatagramSocket rogueSocket = new DatagramSocket(new InetSocketAddress("127.0.0.1", 0))) {
            int roguePort = rogueSocket.getLocalPort();

            Thread rogueThread = new Thread(() -> {
                byte[] buf = new byte[512];
                while (rogueRunning.get() && !rogueSocket.isClosed()) {
                    try {
                        DatagramPacket req = new DatagramPacket(buf, buf.length);
                        rogueSocket.receive(req);
                        byte[] fakeReply = "{\"protocol\":\"WRONG_PROTO\",\"version\":\"1.0\",\"type\":\"DISCOVERY_RESPONSE\",\"tcpPort\":9090}"
                                .getBytes(DiscoveryConfig.CHARSET);
                        DatagramPacket resp = new DatagramPacket(fakeReply, fakeReply.length, req.getAddress(), req.getPort());
                        rogueSocket.send(resp);
                    } catch (IOException ignored) {
                        break;
                    }
                }
            }, "rogue-discovery-responder");
            rogueThread.setDaemon(true);
            rogueThread.start();

            DiscoveryClient discoveryClient = new DiscoveryClient(roguePort, "127.0.0.1", 300, 1);
            assertTrue(discoveryClient.discoverServer().isEmpty(), "Rogue invalid response must be ignored");
            assertThrows(TcpClientException.class, () -> CustomerClient.discoverAndConnect(discoveryClient));
        } finally {
            rogueRunning.set(false);
        }
    }

    @Test
    @DisplayName("discoverAllServers collects distinct discovered server endpoints")
    void shouldCollectDiscoveredServerEndpoints() {
        try (DiscoveryServer server = new DiscoveryServer(0, 19292, "BranchServerA", "127.0.0.1")) {
            server.start();
            DiscoveryClient client = new DiscoveryClient(server.getBoundPort(), "127.0.0.1", 600, 1);
            List<DiscoveryResult> servers = client.discoverAllServers(400);

            assertEquals(1, servers.size());
            DiscoveryResult found = servers.get(0);
            assertEquals("127.0.0.1", found.getHost());
            assertEquals(19292, found.getTcpPort());
            assertEquals("BranchServerA", found.getServerName());
        }
    }

    private static void waitForServerRunning(QueueLessServer server, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (server.isRunning() && server.getDiscoveryServer() != null && server.getDiscoveryServer().isRunning()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new IllegalStateException("QueueLessServer did not start within " + timeoutMs + " ms");
    }

    private static void waitForNioServerRunning(NioServer server, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (server.isRunning()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new IllegalStateException("NioServer did not start within " + timeoutMs + " ms");
    }
}
