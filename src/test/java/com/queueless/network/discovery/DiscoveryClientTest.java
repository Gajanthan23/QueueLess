package com.queueless.network.discovery;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link DiscoveryClient}.
 * <p>
 * Tests constructor parameter constraints, timeout behavior when no server is running,
 * and caller-controlled fallback mechanisms without launching an active server.
 * </p>
 */
class DiscoveryClientTest {

    @Test
    @DisplayName("Default constructor initializes expected protocol parameters")
    void shouldInitializeWithDefaultParameters() {
        DiscoveryClient client = new DiscoveryClient();

        assertEquals(DiscoveryConfig.DEFAULT_DISCOVERY_PORT, client.getDiscoveryPort());
        assertEquals(DiscoveryConfig.DEFAULT_BROADCAST_ADDRESS, client.getBroadcastAddress());
        assertEquals(DiscoveryConfig.DEFAULT_TOTAL_TIMEOUT_MS, client.getTotalTimeoutMs());
        assertEquals(DiscoveryConfig.DEFAULT_MAX_ATTEMPTS, client.getMaxAttempts());
    }

    @Test
    @DisplayName("Custom constructor correctly configures parameters")
    void shouldInitializeWithCustomParameters() {
        DiscoveryClient client = new DiscoveryClient(8899, "127.0.0.1", 1500, 2);

        assertEquals(8899, client.getDiscoveryPort());
        assertEquals("127.0.0.1", client.getBroadcastAddress());
        assertEquals(1500, client.getTotalTimeoutMs());
        assertEquals(2, client.getMaxAttempts());
    }

    @Test
    @DisplayName("Constructor throws IllegalArgumentException for invalid arguments")
    void shouldValidateConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(0));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(70000));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(8888, null, 1000, 1));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(8888, "   ", 1000, 1));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(8888, "255.255.255.255", 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(8888, "255.255.255.255", -100, 1));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryClient(8888, "255.255.255.255", 1000, 0));
    }

    @Test
    @DisplayName("discoverServer returns Optional.empty() when no server is running and does NOT fall back to localhost")
    void shouldReturnEmptyWhenNoServerIsRunning() {
        // Use a test port unlikely to have a listener, with a short 250ms deadline
        int unusedPort = 59123;
        DiscoveryClient client = new DiscoveryClient(unusedPort, "127.0.0.1", 250, 1);

        Optional<DiscoveryResult> result = client.discoverServer();

        assertNotNull(result);
        assertFalse(result.isPresent(), "Must return empty Optional when no server responds");
    }

    @Test
    @DisplayName("discoverWithFallback returns caller-configured coordinates when discovery times out")
    void shouldReturnFallbackWhenServerUnavailable() {
        int unusedPort = 59124;
        DiscoveryClient client = new DiscoveryClient(unusedPort, "127.0.0.1", 250, 1);

        DiscoveryResult result = client.discoverWithFallback("10.0.0.99", 9191);

        assertNotNull(result);
        assertTrue(result.isFallback(), "Result should be marked as fallback");
        assertEquals("10.0.0.99", result.getHost());
        assertEquals(9191, result.getTcpPort());
    }
}
