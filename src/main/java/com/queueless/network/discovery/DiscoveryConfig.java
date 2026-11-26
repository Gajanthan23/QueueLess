package com.queueless.network.discovery;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Protocol configuration, constants, validation helpers, and JSON payload generators
 * for the QueueLess UDP Broadcast Server Discovery mechanism.
 * <p>
 * This class defines the discovery protocol parameters, message schemas, and validation
 * utilities without introducing external JSON library dependencies. All messages use
 * UTF-8 encoding.
 * </p>
 */
public final class DiscoveryConfig {

    /**
     * Unique protocol signature distinguishing QueueLess discovery packets from arbitrary UDP traffic.
     */
    public static final String PROTOCOL_IDENTIFIER = "QUEUETCP_DISCOVERY";

    /**
     * Discovery protocol version.
     */
    public static final String PROTOCOL_VERSION = "1.0";

    /**
     * Default UDP discovery port (provisional, subject to final team confirmation).
     */
    public static final int DEFAULT_DISCOVERY_PORT = 8888;

    /**
     * Standard IPv4 local subnet broadcast address.
     */
    public static final String DEFAULT_BROADCAST_ADDRESS = "255.255.255.255";

    /**
     * Standard server instance name if none is explicitly configured.
     */
    public static final String DEFAULT_SERVER_NAME = "QueueLessCentralServer";

    /**
     * Operation type string identifying a discovery probe from client to server.
     */
    public static final String TYPE_REQUEST = "DISCOVERY_REQUEST";

    /**
     * Operation type string identifying a discovery response from server to client.
     */
    public static final String TYPE_RESPONSE = "DISCOVERY_RESPONSE";

    /**
     * Maximum allowed size for a discovery UDP datagram packet in bytes (well under standard 1500 MTU).
     */
    public static final int MAX_DATAGRAM_SIZE = 512;

    /**
     * Default cumulative discovery deadline in milliseconds across all retry attempts.
     */
    public static final int DEFAULT_TOTAL_TIMEOUT_MS = 3_000;

    /**
     * Default number of probe attempts within the total deadline.
     */
    public static final int DEFAULT_MAX_ATTEMPTS = 3;

    /**
     * Standard character set for all discovery messages.
     */
    public static final Charset CHARSET = StandardCharsets.UTF_8;

    private DiscoveryConfig() {
        // Utility / configuration class
    }

    /**
     * Validates whether a port number is within the valid TCP/UDP port range (1 to 65535).
     *
     * @param port the port number to test
     * @return {@code true} if the port is valid, {@code false} otherwise
     */
    public static boolean isValidPort(int port) {
        return port >= 1 && port <= 65535;
    }

    /**
     * Validates that a given port is within the valid range, throwing an exception if invalid.
     *
     * @param port the port number to validate
     * @return the valid port number
     * @throws IllegalArgumentException if the port is not between 1 and 65535
     */
    public static int validatePort(int port) {
        if (!isValidPort(port)) {
            throw new IllegalArgumentException("Port number must be between 1 and 65535, but was: " + port);
        }
        return port;
    }

    /**
     * Builds a single-line JSON discovery request payload.
     *
     * @return UTF-8 formatted discovery request string
     */
    public static String buildRequestPayload() {
        return "{\"protocol\":\"" + PROTOCOL_IDENTIFIER + "\","
                + "\"version\":\"" + PROTOCOL_VERSION + "\","
                + "\"type\":\"" + TYPE_REQUEST + "\"}";
    }

    /**
     * Builds a single-line JSON discovery response payload without an explicit advertised address.
     *
     * @param serverName the name of the central server instance
     * @param tcpPort    the actual TCP port on which the central server is listening
     * @return UTF-8 formatted discovery response string
     */
    public static String buildResponsePayload(String serverName, int tcpPort) {
        return buildResponsePayload(serverName, tcpPort, null);
    }

    /**
     * Builds a single-line JSON discovery response payload with an optional advertised address.
     *
     * @param serverName        the name of the central server instance
     * @param tcpPort           the actual TCP port on which the central server is listening
     * @param advertisedAddress optional IP or hostname advertised to clients (nullable)
     * @return UTF-8 formatted discovery response string
     */
    public static String buildResponsePayload(String serverName, int tcpPort, String advertisedAddress) {
        validatePort(tcpPort);
        String name = (serverName == null || serverName.isBlank()) ? DEFAULT_SERVER_NAME : serverName.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"protocol\":\"").append(PROTOCOL_IDENTIFIER).append("\",")
                .append("\"version\":\"").append(PROTOCOL_VERSION).append("\",")
                .append("\"type\":\"").append(TYPE_RESPONSE).append("\",")
                .append("\"serverName\":\"").append(escapeJson(name)).append("\",")
                .append("\"tcpPort\":").append(tcpPort);

        if (advertisedAddress != null && !advertisedAddress.isBlank()) {
            sb.append(",\"advertisedAddress\":\"").append(escapeJson(advertisedAddress.trim())).append("\"");
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * Validates whether a raw incoming UDP datagram string is a valid QueueLess discovery request.
     *
     * @param message the raw message received over UDP
     * @return {@code true} if the message adheres to the discovery request contract, {@code false} otherwise
     */
    public static boolean isValidRequest(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String protocol = extractStringField(message, "protocol");
        String version = extractStringField(message, "version");
        String type = extractStringField(message, "type");

        return PROTOCOL_IDENTIFIER.equals(protocol)
                && PROTOCOL_VERSION.equals(version)
                && TYPE_REQUEST.equals(type);
    }

    /**
     * Validates whether a raw incoming UDP datagram string is a valid QueueLess discovery response.
     *
     * @param message the raw message received over UDP
     * @return {@code true} if the message adheres to the discovery response contract, {@code false} otherwise
     */
    public static boolean isValidResponse(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String protocol = extractStringField(message, "protocol");
        String version = extractStringField(message, "version");
        String type = extractStringField(message, "type");
        Integer tcpPort = extractIntField(message, "tcpPort");
        String serverName = extractStringField(message, "serverName");

        return PROTOCOL_IDENTIFIER.equals(protocol)
                && PROTOCOL_VERSION.equals(version)
                && TYPE_RESPONSE.equals(type)
                && tcpPort != null && isValidPort(tcpPort)
                && serverName != null && !serverName.isBlank();
    }

    /**
     * Extracts the actual TCP port from a valid discovery response message.
     *
     * @param message raw discovery response JSON string
     * @return the advertised TCP port, or {@code null} if not found or invalid
     */
    public static Integer extractTcpPort(String message) {
        Integer port = extractIntField(message, "tcpPort");
        if (port != null && isValidPort(port)) {
            return port;
        }
        return null;
    }

    /**
     * Extracts the server name from a valid discovery response message.
     *
     * @param message raw discovery response JSON string
     * @return the server name, or {@code null} if missing
     */
    public static String extractServerName(String message) {
        return extractStringField(message, "serverName");
    }

    /**
     * Extracts the optional advertised IP address or hostname from a discovery response message.
     *
     * @param message raw discovery response JSON string
     * @return the advertised address, or {@code null} if omitted
     */
    public static String extractAdvertisedAddress(String message) {
        return extractStringField(message, "advertisedAddress");
    }

    // --- Private JSON Helper Utilities ---

    private static String extractStringField(String json, String fieldName) {
        if (json == null) {
            return null;
        }
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            return unescapeJson(matcher.group(1));
        }
        return null;
    }

    private static Integer extractIntField(String json, String fieldName) {
        if (json == null) {
            return null;
        }
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*(-?\\d+)");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String unescapeJson(String input) {
        if (input == null || !input.contains("\\")) {
            return input;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch == '\\' && i + 1 < input.length()) {
                char next = input.charAt(i + 1);
                switch (next) {
                    case '"' -> { sb.append('"'); i++; }
                    case '\\' -> { sb.append('\\'); i++; }
                    case '/' -> { sb.append('/'); i++; }
                    case 'b' -> { sb.append('\b'); i++; }
                    case 'f' -> { sb.append('\f'); i++; }
                    case 'n' -> { sb.append('\n'); i++; }
                    case 'r' -> { sb.append('\r'); i++; }
                    case 't' -> { sb.append('\t'); i++; }
                    default -> sb.append(ch);
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
