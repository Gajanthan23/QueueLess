package com.queueless.network.discovery;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link DiscoveryResult}.
 */
class DiscoveryResultTest {

    @Test
    @DisplayName("Constructor correctly sets and exposes all fields")
    void shouldSetAndExposeAllFields() {
        DiscoveryResult result = new DiscoveryResult("192.168.1.50", 9090, "QueueServer1", 25);

        assertEquals("192.168.1.50", result.getHost());
        assertEquals(9090, result.getTcpPort());
        assertEquals(9090, result.getPort());
        assertEquals("QueueServer1", result.getServerName());
        assertEquals(25, result.getResponseTimeMs());
        assertFalse(result.isFallback());
        assertEquals("192.168.1.50:9090", result.toEndpointString());
    }

    @Test
    @DisplayName("Default server name used when null or blank is provided")
    void shouldUseDefaultServerNameWhenBlank() {
        DiscoveryResult result = new DiscoveryResult("10.0.0.1", 9090, "   ", 10);
        assertEquals(DiscoveryConfig.DEFAULT_SERVER_NAME, result.getServerName());
    }

    @Test
    @DisplayName("createDefaultFallback generates 127.0.0.1:9090 with fallback flag true")
    void shouldCreateDefaultFallback() {
        DiscoveryResult fallback = DiscoveryResult.createDefaultFallback();

        assertEquals("127.0.0.1", fallback.getHost());
        assertEquals(9090, fallback.getTcpPort());
        assertTrue(fallback.isFallback());
        assertEquals(0, fallback.getResponseTimeMs());
        assertEquals("127.0.0.1:9090", fallback.toEndpointString());
    }

    @Test
    @DisplayName("createFallback generates custom coordinates with fallback flag true")
    void shouldCreateCustomFallback() {
        DiscoveryResult fallback = DiscoveryResult.createFallback("192.168.1.100", 9999);

        assertEquals("192.168.1.100", fallback.getHost());
        assertEquals(9999, fallback.getTcpPort());
        assertTrue(fallback.isFallback());
        assertEquals("192.168.1.100:9999", fallback.toEndpointString());
    }

    @Test
    @DisplayName("Constructor throws IllegalArgumentException for illegal arguments")
    void shouldValidateConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryResult(null, 9090, "Server", 0));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryResult("  ", 9090, "Server", 0));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryResult("127.0.0.1", 0, "Server", 0));
        assertThrows(IllegalArgumentException.class, () -> new DiscoveryResult("127.0.0.1", 70000, "Server", 0));
    }

    @Test
    @DisplayName("equals and hashCode contract satisfied")
    void shouldSatisfyEqualsAndHashCodeContract() {
        DiscoveryResult r1 = new DiscoveryResult("192.168.1.1", 9090, "ServerA", 15);
        DiscoveryResult r2 = new DiscoveryResult("192.168.1.1", 9090, "ServerA", 50); // latency difference ignored in equals
        DiscoveryResult r3 = new DiscoveryResult("192.168.1.2", 9090, "ServerA", 15);

        assertEquals(r1, r2);
        assertEquals(r1.hashCode(), r2.hashCode());
        assertNotEquals(r1, r3);
        assertNotNull(r1.toString());
    }
}
