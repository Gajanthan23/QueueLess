package com.queueless.network.discovery;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end loopback integration tests verifying cooperation between
 * {@link DiscoveryServer} and {@link DiscoveryClient}.
 * <p>
 * Uses ephemeral UDP ports (port 0) to avoid socket binding collisions during automated testing.
 * </p>
 */
class DiscoveryIntegrationTest {

    private DiscoveryServer server;

    @AfterEach
    void tearDown() {
        if (server != null && server.isRunning()) {
            server.stop();
        }
    }

    @Test
    @DisplayName("DiscoveryClient successfully discovers running DiscoveryServer")
    void shouldDiscoverRunningServer() {
        int expectedTcpPort = 9090;
        String expectedServerName = "ProductionQueueServer";

        server = new DiscoveryServer(0, expectedTcpPort, expectedServerName);
        server.start();

        int discoveryPort = server.getBoundPort();
        DiscoveryClient client = new DiscoveryClient(discoveryPort, "127.0.0.1", 2000, 2);

        Optional<DiscoveryResult> resultOpt = client.discoverServer();

        assertTrue(resultOpt.isPresent(), "Discovery client should find the running server");
        DiscoveryResult result = resultOpt.get();

        assertNotNull(result.getHost());
        assertEquals(expectedTcpPort, result.getTcpPort());
        assertEquals(expectedServerName, result.getServerName());
        assertFalse(result.isFallback(), "Result should be from live discovery, not fallback");
        assertTrue(result.getResponseTimeMs() >= 0, "Response time should be non-negative");
        assertEquals(result.getHost() + ":" + expectedTcpPort, result.toEndpointString());
    }

    @Test
    @DisplayName("DiscoveryClient discovers dynamic/configurable TCP server port")
    void shouldDiscoverDynamicTcpPort() {
        int dynamicTcpPort = 9876;
        server = new DiscoveryServer(0, dynamicTcpPort, "DynamicPortServer");
        server.start();

        DiscoveryClient client = new DiscoveryClient(server.getBoundPort(), "127.0.0.1", 2000, 2);
        Optional<DiscoveryResult> result = client.discoverServer();

        assertTrue(result.isPresent());
        assertEquals(dynamicTcpPort, result.get().getTcpPort(), "Should discover the actual configured dynamic TCP port");
    }

    @Test
    @DisplayName("DiscoveryClient extracts advertised address when configured on server")
    void shouldExtractAdvertisedAddress() {
        String customAdvertisedIp = "192.168.1.155";
        server = new DiscoveryServer(0, 9090, "MultiNicServer", customAdvertisedIp);
        server.start();

        DiscoveryClient client = new DiscoveryClient(server.getBoundPort(), "127.0.0.1", 2000, 2);
        Optional<DiscoveryResult> result = client.discoverServer();

        assertTrue(result.isPresent());
        assertEquals(customAdvertisedIp, result.get().getHost(), "Should extract the server's explicitly advertised IP");
    }

    @Test
    @DisplayName("DiscoveryClient times out after server is stopped and does NOT connect to localhost")
    void shouldTimeoutWhenServerStops() {
        server = new DiscoveryServer(0, 9090, "TemporaryServer");
        server.start();
        int boundPort = server.getBoundPort();

        // Stop server immediately
        server.stop();
        assertFalse(server.isRunning());

        DiscoveryClient client = new DiscoveryClient(boundPort, "127.0.0.1", 300, 1);
        Optional<DiscoveryResult> result = client.discoverServer();

        assertFalse(result.isPresent(), "Client should time out and return empty when server is stopped");
    }

    @Test
    @DisplayName("DiscoveryClient discovers server after server restart")
    void shouldDiscoverAfterServerRestart() {
        server = new DiscoveryServer(0, 9090, "RestartServer");
        server.start();
        server.stop();

        // Restart on new ephemeral port
        server.start();
        assertTrue(server.isRunning());

        DiscoveryClient client = new DiscoveryClient(server.getBoundPort(), "127.0.0.1", 2000, 2);
        Optional<DiscoveryResult> result = client.discoverServer();

        assertTrue(result.isPresent(), "Client should discover the restarted server");
        assertEquals(9090, result.get().getTcpPort());
    }

    @Test
    @DisplayName("discoverAllServers collects active servers")
    void shouldDiscoverAllServers() {
        server = new DiscoveryServer(0, 9090, "SubnetServer");
        server.start();

        DiscoveryClient client = new DiscoveryClient(server.getBoundPort(), "127.0.0.1", 1000, 1);
        List<DiscoveryResult> allServers = client.discoverAllServers(600);

        assertNotNull(allServers);
        assertFalse(allServers.isEmpty(), "discoverAllServers should collect the active server");
        assertEquals(1, allServers.size());
        assertEquals(9090, allServers.get(0).getTcpPort());
    }

    @Test
    @DisplayName("Server continues responding to valid client after discarding invalid and oversized packets")
    void shouldSurviveInvalidAndOversizedPackets() throws IOException {
        server = new DiscoveryServer(0, 9090, "ResilientServer");
        server.start();
        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        // 1. Send invalid packet
        try (DatagramSocket junkSocket = new DatagramSocket()) {
            byte[] junk = "RANDOM_CORRUPT_BYTES_XYZ".getBytes(DiscoveryConfig.CHARSET);
            junkSocket.send(new DatagramPacket(junk, junk.length, localhost, serverPort));

            // 2. Send oversized packet (513 bytes)
            byte[] oversized = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE + 1];
            junkSocket.send(new DatagramPacket(oversized, oversized.length, localhost, serverPort));
        }

        // 3. Normal client should still discover server cleanly
        DiscoveryClient client = new DiscoveryClient(serverPort, "127.0.0.1", 2000, 2);
        Optional<DiscoveryResult> result = client.discoverServer();

        assertTrue(result.isPresent(), "Server should still respond to valid discovery client after junk traffic");
        assertEquals(9090, result.get().getTcpPort());
    }
}
