package com.queueless.network.multicast;

import com.queueless.common.MessageProtocol;
import com.queueless.common.MessageProtocol.ProtocolException;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable data model representing a real-time UDP Multicast announcement in the QueueLess system.
 *
 * <h2>JSON Wire Format</h2>
 * <pre>{@code
 * {
 *   "type": "TOKEN_CALLED",
 *   "tokenNumber": "A025",
 *   "serviceId": "REGISTRATION",
 *   "counterId": "COUNTER_2"
 * }
 * }</pre>
 */
public final class AnnouncementMessage {

    /**
     * Supported real-time multicast announcement event types.
     */
    public enum AnnouncementType {
        TOKEN_CALLED,
        COUNTER_ASSIGNED;

        /**
         * Parses a string into an {@link AnnouncementType}.
         *
         * @param value string name of the announcement type
         * @return matching {@link AnnouncementType}
         * @throws IllegalArgumentException if null, blank, or unrecognized
         */
        public static AnnouncementType fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Announcement type cannot be null or blank");
            }
            try {
                return AnnouncementType.valueOf(value.trim());
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Unsupported announcement type: " + value, ex);
            }
        }
    }

    private final AnnouncementType type;
    private final String tokenNumber;
    private final String serviceId;
    private final String counterId;

    /**
     * Constructs a validated {@link AnnouncementMessage}.
     *
     * @param type        the announcement event type ({@link AnnouncementType#TOKEN_CALLED} or {@link AnnouncementType#COUNTER_ASSIGNED})
     * @param tokenNumber the called or assigned virtual token number (e.g., {@code "A025"})
     * @param serviceId   the service identifier (e.g., {@code "REGISTRATION"})
     * @param counterId   the staff counter identifier (e.g., {@code "COUNTER_2"})
     * @throws IllegalArgumentException if any parameter is null or blank
     */
    public AnnouncementMessage(AnnouncementType type, String tokenNumber, String serviceId, String counterId) {
        if (type == null) {
            throw new IllegalArgumentException("type cannot be null");
        }
        this.type = type;
        this.tokenNumber = requireNonBlank(tokenNumber, "tokenNumber");
        this.serviceId = requireNonBlank(serviceId, "serviceId");
        this.counterId = requireNonBlank(counterId, "counterId");
    }

    /**
     * Factory method for creating a {@link AnnouncementType#TOKEN_CALLED} announcement.
     *
     * @param tokenNumber called virtual token number
     * @param serviceId   service queue identifier
     * @param counterId   assigned counter identifier
     * @return validated {@link AnnouncementMessage}
     */
    public static AnnouncementMessage tokenCalled(String tokenNumber, String serviceId, String counterId) {
        return new AnnouncementMessage(AnnouncementType.TOKEN_CALLED, tokenNumber, serviceId, counterId);
    }

    /**
     * Factory method for creating a {@link AnnouncementType#COUNTER_ASSIGNED} announcement.
     *
     * @param tokenNumber assigned virtual token number
     * @param serviceId   service queue identifier
     * @param counterId   assigned counter identifier
     * @return validated {@link AnnouncementMessage}
     */
    public static AnnouncementMessage counterAssigned(String tokenNumber, String serviceId, String counterId) {
        return new AnnouncementMessage(AnnouncementType.COUNTER_ASSIGNED, tokenNumber, serviceId, counterId);
    }

    public AnnouncementType getType() {
        return type;
    }

    public String getTokenNumber() {
        return tokenNumber;
    }

    public String getServiceId() {
        return serviceId;
    }

    public String getCounterId() {
        return counterId;
    }

    /**
     * Serializes this announcement message into a compact UTF-8 JSON string.
     *
     * @return JSON string representation
     */
    public String toJson() {
        return "{\"type\":\"" + type.name() + "\","
                + "\"tokenNumber\":\"" + escapeJson(tokenNumber) + "\","
                + "\"serviceId\":\"" + escapeJson(serviceId) + "\","
                + "\"counterId\":\"" + escapeJson(counterId) + "\"}";
    }

    /**
     * Deserializes and validates an {@link AnnouncementMessage} from a JSON string.
     *
     * @param json UTF-8 JSON payload received over UDP multicast
     * @return parsed and validated {@link AnnouncementMessage}
     * @throws IllegalArgumentException if the JSON syntax is invalid or required fields are missing/invalid
     */
    public static AnnouncementMessage fromJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Announcement JSON cannot be null or blank");
        }
        String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new IllegalArgumentException("Invalid announcement JSON: must be a JSON object");
        }

        // Verify overall JSON syntax using a round-trip check or field extraction
        // Extract and validate all four required string fields
        String typeStr = extractRequiredStringField(trimmed, "type");
        String tokenNumber = extractRequiredStringField(trimmed, "tokenNumber");
        String serviceId = extractRequiredStringField(trimmed, "serviceId");
        String counterId = extractRequiredStringField(trimmed, "counterId");

        // Also verify no syntax corruption (such as unclosed braces or invalid tokens) by wrapping as a dummy protocol response/request check
        validateJsonObjectSyntax(trimmed);

        AnnouncementType type = AnnouncementType.fromString(typeStr);
        return new AnnouncementMessage(type, tokenNumber, serviceId, counterId);
    }

    /**
     * Checks whether a raw string is a valid serialized {@link AnnouncementMessage}.
     *
     * @param json candidate JSON string
     * @return {@code true} if valid, {@code false} otherwise
     */
    public static boolean isValidJson(String json) {
        try {
            fromJson(json);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static void validateJsonObjectSyntax(String jsonObject) {
        try {
            // Reuse MessageProtocol's strict RFC 8259 parser by embedding the object as payload
            String envelope = "{\"requestId\":\"syntax-check\",\"type\":\"PING\",\"payload\":" + jsonObject + "}";
            MessageProtocol.deserializeRequest(envelope);
        } catch (ProtocolException ex) {
            throw new IllegalArgumentException("Malformed announcement JSON: " + ex.getMessage(), ex);
        }
    }

    private static String extractRequiredStringField(String json, String fieldName) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(fieldName) + "\"\\s*:\\s*\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            throw new IllegalArgumentException("Missing or non-string required announcement field: " + fieldName);
        }
        String value = unescapeJson(matcher.group(1));
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Announcement field '" + fieldName + "' cannot be blank");
        }
        return value.trim();
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be null or blank");
        }
        return value.trim();
    }

    private static String escapeJson(String input) {
        StringBuilder sb = new StringBuilder(input.length());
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
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch == '\\' && i + 1 < input.length()) {
                char next = input.charAt(++i);
                switch (next) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    default -> sb.append(next);
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AnnouncementMessage that)) return false;
        return type == that.type
                && Objects.equals(tokenNumber, that.tokenNumber)
                && Objects.equals(serviceId, that.serviceId)
                && Objects.equals(counterId, that.counterId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, tokenNumber, serviceId, counterId);
    }

    @Override
    public String toString() {
        return toJson();
    }
}
