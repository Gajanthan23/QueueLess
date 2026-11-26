package com.queueless.network.discovery;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit and loopback integration tests for {@link DiscoveryServer}.
 * <p>
 * Uses ephemeral UDP ports (port 0) to ensure reliable, collision-free execution.
 * </p>
 */
class DiscoveryServerTest {

    private DiscoveryServer server;

    @AfterEach
    void tearDown() {
        if (server != null && server.isRunning()) {
            server.stop();
        }
    }

    @Test
    @DisplayName("DiscoveryServer starts and stops cleanly")
    void shouldStartAndStopCleanly() {
        server = new DiscoveryServer(0, 9090, "TestServer");
        assertFalse(server.isRunning(), "Server should not be running prior to start()");

        server.start();
        assertTrue(server.isRunning(), "Server should be running after start()");
        assertTrue(server.getBoundPort() > 0, "Server should be bound to a valid ephemeral UDP port");

        // Duplicate start() should throw IllegalStateException
        assertThrows(IllegalStateException.class, () -> server.start());

        server.stop();
        assertFalse(server.isRunning(), "Server should not be running after stop()");

        // Redundant stop() call should be safe and idempotent
        server.stop();
        assertFalse(server.isRunning());
    }

    @Test
    @DisplayName("Valid UDP discovery request receives compliant JSON discovery response")
    void shouldRespondToValidDiscoveryRequest() throws IOException {
        int expectedTcpPort = 9090;
        String expectedServerName = "CentralQueueServer";
        server = new DiscoveryServer(0, expectedTcpPort, expectedServerName);
        server.start();

        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(2000);

            // Send valid discovery request
            String requestJson = DiscoveryConfig.buildRequestPayload();
            byte[] requestBytes = requestJson.getBytes(DiscoveryConfig.CHARSET);
            DatagramPacket requestPacket = new DatagramPacket(requestBytes, requestBytes.length, localhost, serverPort);
            clientSocket.send(requestPacket);

            // Receive response
            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            clientSocket.receive(responsePacket);

            String responseJson = new String(
                    responsePacket.getData(),
                    responsePacket.getOffset(),
                    responsePacket.getLength(),
                    DiscoveryConfig.CHARSET
            );

            assertNotNull(responseJson);
            assertTrue(DiscoveryConfig.isValidResponse(responseJson), "Response should be valid according to DiscoveryConfig");
            assertEquals(expectedTcpPort, DiscoveryConfig.extractTcpPort(responseJson));
            assertEquals(expectedServerName, DiscoveryConfig.extractServerName(responseJson));
        }
    }

    @Test
    @DisplayName("Invalid UDP request is ignored without sending any response")
    void shouldIgnoreInvalidDiscoveryRequest() throws IOException {
        server = new DiscoveryServer(0, 9090, "TestServer");
        server.start();

        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(300);

            // Send non-protocol random packet
            byte[] invalidBytes = "UNKNOWN_NON_PROTOCOL_MESSAGE".getBytes(DiscoveryConfig.CHARSET);
            DatagramPacket requestPacket = new DatagramPacket(invalidBytes, invalidBytes.length, localhost, serverPort);
            clientSocket.send(requestPacket);

            // Client should time out because server ignores invalid packets
            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            assertThrows(SocketTimeoutException.class, () -> clientSocket.receive(responsePacket),
                    "Server should not send any response for an invalid discovery request");
        }
    }

    @Test
    @DisplayName("DiscoveryServer advertises the actual configured TCP listening port")
    void shouldAdvertiseConfiguredActualTcpPort() throws IOException {
        int actualDynamicTcpPort = 9876;
        server = new DiscoveryServer(0, actualDynamicTcpPort, "TestServer");
        server.start();

        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(2000);

            byte[] requestBytes = DiscoveryConfig.buildRequestPayload().getBytes(DiscoveryConfig.CHARSET);
            DatagramPacket requestPacket = new DatagramPacket(requestBytes, requestBytes.length, localhost, serverPort);
            clientSocket.send(requestPacket);

            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            clientSocket.receive(responsePacket);

            String responseJson = new String(
                    responsePacket.getData(),
                    responsePacket.getOffset(),
                    responsePacket.getLength(),
                    DiscoveryConfig.CHARSET
            );

            assertEquals(actualDynamicTcpPort, DiscoveryConfig.extractTcpPort(responseJson),
                    "Advertised TCP port must match the actual configured TCP port");
        }
    }

    @Test
    @DisplayName("DiscoveryServer includes advertised address when explicitly configured")
    void shouldIncludeAdvertisedAddressWhenConfigured() throws IOException {
        String explicitAddress = "192.168.1.150";
        server = new DiscoveryServer(0, 9090, "MultiNicServer", explicitAddress);
        server.start();

        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(2000);

            byte[] requestBytes = DiscoveryConfig.buildRequestPayload().getBytes(DiscoveryConfig.CHARSET);
            DatagramPacket requestPacket = new DatagramPacket(requestBytes, requestBytes.length, localhost, serverPort);
            clientSocket.send(requestPacket);

            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            clientSocket.receive(responsePacket);

            String responseJson = new String(
                    responsePacket.getData(),
                    responsePacket.getOffset(),
                    responsePacket.getLength(),
                    DiscoveryConfig.CHARSET
            );

            assertEquals(explicitAddress, DiscoveryConfig.extractAdvertisedAddress(responseJson));
        }
    }

    @Test
    @DisplayName("Constructor throws IllegalArgumentException for invalid port configurations")
    void shouldValidateConstructorParameters() {
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryServer(-1, 9090, "Test"));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryServer(70000, 9090, "Test"));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryServer(8888, 0, "Test"));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryServer(8888, -10, "Test"));
    }

    @Test
    @DisplayName("Oversized UDP datagram is ignored without sending any response")
    void shouldIgnoreOversizedDatagram() throws IOException {
        server = new DiscoveryServer(0, 9090, "TestServer");
        server.start();

        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(300);

            // Build a valid request prefix padded to exceed MAX_DATAGRAM_SIZE
            String validPrefix = DiscoveryConfig.buildRequestPayload();
            byte[] padding = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE + 1];
            byte[] prefixBytes = validPrefix.getBytes(DiscoveryConfig.CHARSET);
            System.arraycopy(prefixBytes, 0, padding, 0, prefixBytes.length);
            // Fill the rest with spaces so the JSON prefix remains valid if parsed
            for (int i = prefixBytes.length; i < padding.length; i++) {
                padding[i] = (byte) ' ';
            }

            DatagramPacket oversizedPacket = new DatagramPacket(padding, padding.length, localhost, serverPort);
            clientSocket.send(oversizedPacket);

            // Server should drop the oversized packet; client should time out
            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            assertThrows(SocketTimeoutException.class, () -> clientSocket.receive(responsePacket),
                    "Server should not respond to an oversized discovery datagram");
        }
    }

    @Test
    @DisplayName("DiscoveryServer can be stopped and restarted cleanly")
    void shouldSupportStopAndRestart() throws IOException {
        server = new DiscoveryServer(0, 9090, "TestServer");
        server.start();
        int firstPort = server.getBoundPort();
        assertTrue(server.isRunning());

        server.stop();
        assertFalse(server.isRunning());

        // Restart on a new ephemeral port
        server.start();
        assertTrue(server.isRunning());
        assertTrue(server.getBoundPort() > 0);

        // Verify it still responds to requests after restart
        int serverPort = server.getBoundPort();
        InetAddress localhost = InetAddress.getByName("127.0.0.1");

        try (DatagramSocket clientSocket = new DatagramSocket()) {
            clientSocket.setSoTimeout(2000);

            byte[] requestBytes = DiscoveryConfig.buildRequestPayload().getBytes(DiscoveryConfig.CHARSET);
            DatagramPacket requestPacket = new DatagramPacket(requestBytes, requestBytes.length, localhost, serverPort);
            clientSocket.send(requestPacket);

            byte[] buffer = new byte[DiscoveryConfig.MAX_DATAGRAM_SIZE];
            DatagramPacket responsePacket = new DatagramPacket(buffer, buffer.length);
            clientSocket.receive(responsePacket);

            String responseJson = new String(
                    responsePacket.getData(),
                    responsePacket.getOffset(),
                    responsePacket.getLength(),
                    DiscoveryConfig.CHARSET
            );

            assertTrue(DiscoveryConfig.isValidResponse(responseJson),
                    "Server should respond correctly after restart");
        }
    }
}
