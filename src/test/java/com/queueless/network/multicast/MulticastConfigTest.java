package com.queueless.network.multicast;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link MulticastConfig}.
 */
class MulticastConfigTest {

    @Test
    @DisplayName("Default multicast group and port match team-agreed 230.0.0.1:8889")
    void shouldExposeTeamAgreedDefaults() {
        assertEquals("230.0.0.1", MulticastConfig.DEFAULT_MULTICAST_GROUP);
        assertEquals(8889, MulticastConfig.DEFAULT_MULTICAST_PORT);
        assertTrue(MulticastConfig.isValidMulticastGroup(MulticastConfig.DEFAULT_MULTICAST_GROUP));
        assertTrue(MulticastConfig.isValidPort(MulticastConfig.DEFAULT_MULTICAST_PORT));
    }

    @Test
    @DisplayName("Port validation accepts valid ports and rejects out-of-range ports")
    void shouldValidatePorts() {
        assertEquals(8889, MulticastConfig.validatePort(8889));
        assertTrue(MulticastConfig.isValidPort(1));
        assertTrue(MulticastConfig.isValidPort(65535));

        assertFalse(MulticastConfig.isValidPort(0));
        assertFalse(MulticastConfig.isValidPort(-1));
        assertFalse(MulticastConfig.isValidPort(65536));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validatePort(0));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validatePort(70000));
    }

    @ParameterizedTest
    @ValueSource(strings = {"224.0.0.1", "230.0.0.1", "239.1.1.1", "239.255.255.250"})
    @DisplayName("Valid IPv4 multicast addresses are accepted")
    void shouldAcceptValidMulticastAddresses(String group) {
        assertTrue(MulticastConfig.isValidMulticastGroup(group));
        InetAddress resolved = MulticastConfig.validateMulticastGroup(group);
        assertNotNull(resolved);
        assertTrue(resolved.isMulticastAddress());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "127.0.0.1", "192.168.1.100", "10.0.0.1", "255.255.255.255", "999.999.999.999"})
    @DisplayName("Non-multicast or invalid IP addresses are rejected")
    void shouldRejectInvalidMulticastAddresses(String invalidGroup) {
        assertFalse(MulticastConfig.isValidMulticastGroup(invalidGroup));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateMulticastGroup(invalidGroup));
    }

    @Test
    @DisplayName("Null multicast group or null network interface throws IllegalArgumentException")
    void shouldRejectNullArguments() {
        assertFalse(MulticastConfig.isValidMulticastGroup(null));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateMulticastGroup(null));
        assertThrows(IllegalArgumentException.class, () -> MulticastConfig.validateNetworkInterface(null));
    }

    @Test
    @DisplayName("resolveDefaultNetworkInterface returns an active multicast-capable interface")
    void shouldResolveDefaultNetworkInterface() throws SocketException {
        NetworkInterface nif = MulticastConfig.resolveDefaultNetworkInterface();
        assertNotNull(nif);
        assertTrue(nif.isUp());
        assertTrue(nif.supportsMulticast());
    }
}
