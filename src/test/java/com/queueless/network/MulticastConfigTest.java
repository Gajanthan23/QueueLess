package com.queueless.network;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link MulticastConfig}.
 */
class MulticastConfigTest {

    @Test
    @DisplayName("Default configuration provides valid group address, port and TTL")
    void shouldProvideValidDefaultConfiguration() {
        MulticastConfig config = new MulticastConfig();

        assertEquals(MulticastConfig.DEFAULT_GROUP_ADDRESS, config.getGroupAddress());
        assertEquals(MulticastConfig.DEFAULT_PORT, config.getPort());
        assertEquals(MulticastConfig.DEFAULT_TTL, config.getTimeToLive());
        assertEquals("230.0.0.1", config.getGroupAddress());
        assertEquals(4446, config.getPort());
        assertEquals(1, config.getTimeToLive());
    }

    @Test
    @DisplayName("Custom configuration preserves valid parameters")
    void shouldAcceptCustomValidConfiguration() {
        MulticastConfig config = new MulticastConfig("239.255.10.1", 5005, 2);

        assertEquals("239.255.10.1", config.getGroupAddress());
        assertEquals(5005, config.getPort());
        assertEquals(2, config.getTimeToLive());
    }

    @ParameterizedTest
    @ValueSource(strings = {"224.0.0.1", "230.0.0.1", "239.255.255.250", "239.1.2.3"})
    @DisplayName("Valid Class D multicast addresses are accepted")
    void shouldAcceptValidMulticastAddresses(String address) {
        String validated = MulticastConfig.validateMulticastAddress(address);
        assertEquals(address, validated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "192.168.1.1", "10.0.0.1", "8.8.8.8", "invalid-host-name-xyz"})
    @DisplayName("Non-multicast and invalid addresses are rejected")
    void shouldRejectNonMulticastAddresses(String invalidAddress) {
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateMulticastAddress(invalidAddress));
    }

    @Test
    @DisplayName("Null and blank addresses are rejected")
    void shouldRejectNullOrBlankAddress() {
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateMulticastAddress(null));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateMulticastAddress("   "));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 65536, 100000})
    @DisplayName("Invalid port numbers are rejected")
    void shouldRejectInvalidPorts(int invalidPort) {
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validatePort(invalidPort));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 256, 1000})
    @DisplayName("Invalid TTL values are rejected")
    void shouldRejectInvalidTtl(int invalidTtl) {
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateTtl(invalidTtl));
    }

    @Test
    @DisplayName("Equals and hashCode adhere to standard contracts")
    void shouldImplementEqualsAndHashCode() {
        MulticastConfig config1 = new MulticastConfig("230.0.0.1", 4446, 1);
        MulticastConfig config2 = new MulticastConfig("230.0.0.1", 4446, 1);
        MulticastConfig config3 = new MulticastConfig("230.0.0.2", 4446, 1);

        assertEquals(config1, config2);
        assertEquals(config1.hashCode(), config2.hashCode());
        assertNotEquals(config1, config3);
        assertNotNull(config1.toString());
        assertTrue(config1.toString().contains("230.0.0.1"));
    }
}
