package com.queueless.network.discovery;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link DiscoveryConfig} protocol validation, port verification, and JSON payload building.
 */
class DiscoveryConfigTest {

    @Test
    @DisplayName("Generated request payload passes isValidRequest validation")
    void shouldGenerateValidRequestPayload() {
        String request = DiscoveryConfig.buildRequestPayload();
        assertNotNull(request);
        assertTrue(DiscoveryConfig.isValidRequest(request), "Generated request should pass isValidRequest");
        assertTrue(request.contains(DiscoveryConfig.PROTOCOL_IDENTIFIER));
        assertTrue(request.contains(DiscoveryConfig.PROTOCOL_VERSION));
        assertTrue(request.contains(DiscoveryConfig.TYPE_REQUEST));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "random string",
            "{\"invalid\":\"json\"",
            "{\"protocol\":\"OTHER_PROTOCOL\",\"version\":\"1.0\",\"type\":\"DISCOVERY_REQUEST\"}",
            "{\"protocol\":\"QUEUETCP_DISCOVERY\",\"version\":\"9.9\",\"type\":\"DISCOVERY_REQUEST\"}",
            "{\"protocol\":\"QUEUETCP_DISCOVERY\",\"version\":\"1.0\",\"type\":\"UNKNOWN_TYPE\"}",
            "{\"protocol\":\"QUEUETCP_DISCOVERY\",\"version\":\"1.0\",\"type\":\"DISCOVERY_RESPONSE\"}"
    })
    @DisplayName("isValidRequest rejects malformed or invalid request strings")
    void shouldRejectInvalidRequests(String invalidRequest) {
        assertFalse(DiscoveryConfig.isValidRequest(invalidRequest), "Should reject invalid request: " + invalidRequest);
    }

    @Test
    @DisplayName("isValidRequest returns false for null message")
    void shouldRejectNullRequest() {
        assertFalse(DiscoveryConfig.isValidRequest(null));
    }

    @Test
    @DisplayName("Generated response payload passes isValidResponse validation")
    void shouldGenerateValidResponsePayload() {
        String response = DiscoveryConfig.buildResponsePayload("CustomServer", 9090);
        assertNotNull(response);
        assertTrue(DiscoveryConfig.isValidResponse(response), "Generated response should pass isValidResponse");
        assertEquals(9090, DiscoveryConfig.extractTcpPort(response));
        assertEquals("CustomServer", DiscoveryConfig.extractServerName(response));
        assertNull(DiscoveryConfig.extractAdvertisedAddress(response));
    }

    @Test
    @DisplayName("Response payload correctly includes optional advertised address")
    void shouldIncludeAdvertisedAddressWhenProvided() {
        String response = DiscoveryConfig.buildResponsePayload("Server1", 9090, "192.168.1.55");
        assertTrue(DiscoveryConfig.isValidResponse(response));
        assertEquals(9090, DiscoveryConfig.extractTcpPort(response));
        assertEquals("Server1", DiscoveryConfig.extractServerName(response));
        assertEquals("192.168.1.55", DiscoveryConfig.extractAdvertisedAddress(response));
    }

    @Test
    @DisplayName("Response payload uses default server name when null or blank name is provided")
    void shouldUseDefaultServerNameWhenBlank() {
        String response = DiscoveryConfig.buildResponsePayload("  ", 8080);
        assertTrue(DiscoveryConfig.isValidResponse(response));
        assertEquals(DiscoveryConfig.DEFAULT_SERVER_NAME, DiscoveryConfig.extractServerName(response));
    }

    @Test
    @DisplayName("isValidPort accepts valid ports and rejects invalid ports")
    void shouldValidatePortRange() {
        assertTrue(DiscoveryConfig.isValidPort(1));
        assertTrue(DiscoveryConfig.isValidPort(80));
        assertTrue(DiscoveryConfig.isValidPort(8888));
        assertTrue(DiscoveryConfig.isValidPort(9090));
        assertTrue(DiscoveryConfig.isValidPort(65535));

        assertFalse(DiscoveryConfig.isValidPort(0));
        assertFalse(DiscoveryConfig.isValidPort(-1));
        assertFalse(DiscoveryConfig.isValidPort(65536));
        assertFalse(DiscoveryConfig.isValidPort(100000));
    }

    @Test
    @DisplayName("validatePort throws IllegalArgumentException for out-of-range ports")
    void shouldThrowExceptionForInvalidPort() {
        assertEquals(9090, DiscoveryConfig.validatePort(9090));
        assertThrows(IllegalArgumentException.class, () -> DiscoveryConfig.validatePort(0));
        assertThrows(IllegalArgumentException.class, () -> DiscoveryConfig.validatePort(-5));
        assertThrows(IllegalArgumentException.class, () -> DiscoveryConfig.validatePort(70000));
    }
}
