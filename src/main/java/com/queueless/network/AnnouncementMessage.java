package com.queueless.network;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable announcement message distributed over UDP Multicast in the QueueLess system.
 * <p>
 * Supports notifications such as token called, counter assigned, queue metrics announcements,
 * token served, and token skipped. Each message contains standardized fields (`tokenNumber`,
 * `serviceId`, `counterId`, `message`, `timestamp`, `payload`) ensuring full compatibility with
 * the shared {@code MessageProtocol} conventions.
 * </p>
 */
public final class AnnouncementMessage {

    private final String announcementId;
    private final AnnouncementType type;
    private final long timestamp;
    private final String serviceId;
    private final String tokenNumber;
    private final String counterId;
    private final String message;
    private final Map<String, Object> payload;

    /**
     * Creates a fully specified, immutable {@link AnnouncementMessage}.
     *
     * @param announcementId unique identifier for the announcement (UUID generated if null)
     * @param type           category of notification (cannot be null)
     * @param timestamp      epoch timestamp in milliseconds (system time used if <= 0)
     * @param serviceId      service identifier (e.g., "REGISTRATION", "BILLING")
     * @param tokenNumber    called or referenced token number (e.g., "A001")
     * @param counterId      service counter identifier (e.g., "COUNTER-1")
     * @param message        human-readable announcement text
     * @param payload        additional arbitrary metadata or key-value parameters
     */
    public AnnouncementMessage(
            String announcementId,
            AnnouncementType type,
            long timestamp,
            String serviceId,
            String tokenNumber,
            String counterId,
            String message,
            Map<String, Object> payload
    ) {
        this.announcementId = (announcementId == null || announcementId.isBlank())
                ? UUID.randomUUID().toString()
                : announcementId.trim();
        this.type = Objects.requireNonNull(type, "AnnouncementType cannot be null");
        this.timestamp = timestamp > 0 ? timestamp : System.currentTimeMillis();
        this.serviceId = serviceId == null ? null : serviceId.trim();
        this.tokenNumber = tokenNumber == null ? null : tokenNumber.trim();
        this.counterId = counterId == null ? null : counterId.trim();
        this.message = message == null ? "" : message.trim();
        this.payload = payload == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    // ================= Factory Helpers =================

    /**
     * Creates a {@link AnnouncementType#TOKEN_CALLED} announcement.
     *
     * @param serviceId   service queue identifier
     * @param tokenNumber called virtual token number
     * @param counterId   assigned service counter
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage tokenCalled(String serviceId, String tokenNumber, String counterId) {
        String msg = String.format("Token %s, please proceed to %s for %s", tokenNumber, counterId, serviceId);
        return new AnnouncementMessage(null, AnnouncementType.TOKEN_CALLED, System.currentTimeMillis(),
                serviceId, tokenNumber, counterId, msg, null);
    }

    /**
     * Creates a {@link AnnouncementType#TOKEN_CALLED} announcement with custom message text.
     *
     * @param serviceId     service queue identifier
     * @param tokenNumber   called virtual token number
     * @param counterId     assigned service counter
     * @param customMessage custom human-readable announcement text
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage tokenCalled(String serviceId, String tokenNumber, String counterId, String customMessage) {
        return new AnnouncementMessage(null, AnnouncementType.TOKEN_CALLED, System.currentTimeMillis(),
                serviceId, tokenNumber, counterId, customMessage, null);
    }

    /**
     * Creates a {@link AnnouncementType#COUNTER_ASSIGNED} announcement.
     *
     * @param serviceId service queue identifier
     * @param counterId service counter identifier
     * @param staffName staff member assigned to the counter
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage counterAssigned(String serviceId, String counterId, String staffName) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (staffName != null && !staffName.isBlank()) {
            payload.put("staffName", staffName.trim());
        }
        String msg = String.format("Counter %s is now assigned to service %s", counterId, serviceId);
        return new AnnouncementMessage(null, AnnouncementType.COUNTER_ASSIGNED, System.currentTimeMillis(),
                serviceId, null, counterId, msg, payload);
    }

    /**
     * Creates a {@link AnnouncementType#QUEUE_ANNOUNCEMENT} announcement with live queue metrics.
     *
     * @param serviceId    service queue identifier
     * @param waitingCount number of customers currently waiting
     * @param currentToken latest called token or null
     * @param message      announcement details
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage queueAnnouncement(String serviceId, int waitingCount, String currentToken, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("waitingCount", waitingCount);
        if (currentToken != null && !currentToken.isBlank()) {
            payload.put("currentToken", currentToken.trim());
        }
        return new AnnouncementMessage(null, AnnouncementType.QUEUE_ANNOUNCEMENT, System.currentTimeMillis(),
                serviceId, currentToken, null, message, payload);
    }

    /**
     * Creates a {@link AnnouncementType#TOKEN_SERVED} announcement.
     *
     * @param serviceId   service queue identifier
     * @param tokenNumber completed virtual token number
     * @param counterId   counter where service was completed
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage tokenServed(String serviceId, String tokenNumber, String counterId) {
        String msg = String.format("Token %s service completed at %s", tokenNumber, counterId);
        return new AnnouncementMessage(null, AnnouncementType.TOKEN_SERVED, System.currentTimeMillis(),
                serviceId, tokenNumber, counterId, msg, null);
    }

    /**
     * Creates a {@link AnnouncementType#TOKEN_SKIPPED} announcement.
     *
     * @param serviceId   service queue identifier
     * @param tokenNumber skipped virtual token number
     * @param counterId   counter identifier
     * @param reason      reason for skipping (e.g., "NO_SHOW")
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage tokenSkipped(String serviceId, String tokenNumber, String counterId, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason.trim());
        }
        String msg = String.format("Token %s was skipped at %s", tokenNumber, counterId);
        return new AnnouncementMessage(null, AnnouncementType.TOKEN_SKIPPED, System.currentTimeMillis(),
                serviceId, tokenNumber, counterId, msg, payload);
    }

    /**
     * Creates a {@link AnnouncementType#GENERAL_ANNOUNCEMENT} announcement.
     *
     * @param message text of the announcement
     * @param payload extra key-value metadata
     * @return configured {@link AnnouncementMessage}
     */
    public static AnnouncementMessage general(String message, Map<String, Object> payload) {
        return new AnnouncementMessage(null, AnnouncementType.GENERAL_ANNOUNCEMENT, System.currentTimeMillis(),
                null, null, null, message, payload);
    }

    // ================= Getters =================

    public String getAnnouncementId() {
        return announcementId;
    }

    public AnnouncementType getType() {
        return type;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getServiceId() {
        return serviceId;
    }

    public String getTokenNumber() {
        return tokenNumber;
    }

    public String getCounterId() {
        return counterId;
    }

    public String getMessage() {
        return message;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public String getPayloadString(String key) {
        Object val = payload.get(key);
        return val == null ? null : String.valueOf(val);
    }

    public Integer getPayloadInt(String key) {
        Object val = payload.get(key);
        if (val == null) return null;
        if (val instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(val));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ================= Serialization & Deserialization =================

    /**
     * Serializes this announcement message into a single-line JSON string.
     *
     * @return single-line JSON representation
     */
    public String toJson() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("announcementId", announcementId);
        root.put("type", type.name());
        root.put("timestamp", timestamp);
        if (serviceId != null) root.put("serviceId", serviceId);
        if (tokenNumber != null) root.put("tokenNumber", tokenNumber);
        if (counterId != null) root.put("counterId", counterId);
        root.put("message", message);
        root.put("payload", payload);
        return JsonSimple.stringify(root);
    }

    /**
     * Serializes this announcement message into UTF-8 encoded bytes for UDP transmission.
     *
     * @return UTF-8 byte array
     */
    public byte[] toBytes() {
        return toJson().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Deserializes a JSON string into an {@link AnnouncementMessage}.
     *
     * @param json JSON string
     * @return parsed {@link AnnouncementMessage}
     * @throws IllegalArgumentException if JSON is null, blank, or invalid
     */
    public static AnnouncementMessage fromJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Announcement JSON cannot be null or blank");
        }
        Object parsed = JsonSimple.parse(json.trim());
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Invalid announcement JSON: root must be an object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) map;

        String announcementId = getStringOrNull(root, "announcementId");
        String typeStr = getStringOrNull(root, "type");
        if (typeStr == null || typeStr.isBlank()) {
            throw new IllegalArgumentException("Missing required 'type' in announcement message");
        }
        AnnouncementType type = AnnouncementType.fromString(typeStr);

        long timestamp = 0;
        Object tsObj = root.get("timestamp");
        if (tsObj instanceof Number n) {
            timestamp = n.longValue();
        } else if (tsObj instanceof String s) {
            try {
                timestamp = Long.parseLong(s);
            } catch (NumberFormatException ignored) {}
        }

        String serviceId = getStringOrNull(root, "serviceId");
        String tokenNumber = getStringOrNull(root, "tokenNumber");
        String counterId = getStringOrNull(root, "counterId");
        String message = getStringOrNull(root, "message");

        Map<String, Object> payload = Collections.emptyMap();
        Object payloadObj = root.get("payload");
        if (payloadObj instanceof Map<?, ?> pMap) {
            @SuppressWarnings("unchecked")
            Map<String, Object> typedMap = (Map<String, Object>) pMap;
            payload = typedMap;
        }

        return new AnnouncementMessage(announcementId, type, timestamp, serviceId, tokenNumber, counterId, message, payload);
    }

    /**
     * Deserializes a UTF-8 encoded byte array into an {@link AnnouncementMessage}.
     *
     * @param bytes byte array received from UDP datagram packet
     * @return parsed {@link AnnouncementMessage}
     */
    public static AnnouncementMessage fromBytes(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes cannot be null");
        return fromBytes(bytes, 0, bytes.length);
    }

    /**
     * Deserializes a sub-array of a UTF-8 encoded byte buffer into an {@link AnnouncementMessage}.
     *
     * @param bytes  byte array from UDP datagram packet
     * @param offset starting offset
     * @param length number of bytes in datagram
     * @return parsed {@link AnnouncementMessage}
     */
    public static AnnouncementMessage fromBytes(byte[] bytes, int offset, int length) {
        Objects.requireNonNull(bytes, "bytes cannot be null");
        String json = new String(bytes, offset, length, StandardCharsets.UTF_8);
        return fromJson(json);
    }

    private static String getStringOrNull(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val == null ? null : String.valueOf(val).trim();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AnnouncementMessage that)) return false;
        return timestamp == that.timestamp
                && Objects.equals(announcementId, that.announcementId)
                && type == that.type
                && Objects.equals(serviceId, that.serviceId)
                && Objects.equals(tokenNumber, that.tokenNumber)
                && Objects.equals(counterId, that.counterId)
                && Objects.equals(message, that.message)
                && Objects.equals(payload, that.payload);
    }

    @Override
    public int hashCode() {
        return Objects.hash(announcementId, type, timestamp, serviceId, tokenNumber, counterId, message, payload);
    }

    @Override
    public String toString() {
        return toJson();
    }

    /**
     * Lightweight, self-contained RFC 8259 JSON serializer and parser.
     * Ensures AnnouncementMessage has zero external dependencies and remains fully portable.
     */
    static final class JsonSimple {
        private final String input;
        private int pos;

        private JsonSimple(String input) {
            this.input = input;
            this.pos = 0;
        }

        static Object parse(String json) {
            JsonSimple p = new JsonSimple(json);
            p.skipWhitespace();
            Object val = p.readValue();
            p.skipWhitespace();
            if (p.pos < p.input.length()) {
                throw new IllegalArgumentException("Unexpected content after JSON at position " + p.pos);
            }
            return val;
        }

        static String stringify(Object value) {
            StringBuilder sb = new StringBuilder(128);
            writeValue(sb, value);
            return sb.toString();
        }

        private static void writeValue(StringBuilder sb, Object val) {
            if (val == null) {
                sb.append("null");
            } else if (val instanceof String s) {
                writeString(sb, s);
            } else if (val instanceof Number || val instanceof Boolean) {
                sb.append(val);
            } else if (val instanceof Enum<?> e) {
                writeString(sb, e.name());
            } else if (val instanceof Map<?, ?> m) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : m.entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    writeString(sb, String.valueOf(entry.getKey()));
                    sb.append(':');
                    writeValue(sb, entry.getValue());
                }
                sb.append('}');
            } else if (val instanceof Iterable<?> iter) {
                sb.append('[');
                boolean first = true;
                for (Object item : iter) {
                    if (!first) sb.append(',');
                    first = false;
                    writeValue(sb, item);
                }
                sb.append(']');
            } else {
                writeString(sb, String.valueOf(val));
            }
        }

        private static void writeString(StringBuilder sb, String str) {
            sb.append('"');
            for (int i = 0; i < str.length(); i++) {
                char ch = str.charAt(i);
                switch (ch) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\b' -> sb.append("\\b");
                    case '\f' -> sb.append("\\f");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (ch < 0x20) {
                            sb.append(String.format("\\u%04x", (int) ch));
                        } else {
                            sb.append(ch);
                        }
                    }
                }
            }
            sb.append('"');
        }

        private Object readValue() {
            skipWhitespace();
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON input");
            }
            char c = input.charAt(pos);
            return switch (c) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't', 'f' -> readBoolean();
                case 'n' -> readNull();
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield readNumber();
                    }
                    throw new IllegalArgumentException("Unexpected character '" + c + "' at position " + pos);
                }
            };
        }

        private Map<String, Object> readObject() {
            expectChar('{');
            skipWhitespace();
            Map<String, Object> map = new LinkedHashMap<>();
            if (peekChar('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (pos >= input.length() || input.charAt(pos) != '"') {
                    throw new IllegalArgumentException("Expected string key at position " + pos);
                }
                String key = readString();
                skipWhitespace();
                expectChar(':');
                skipWhitespace();
                Object val = readValue();
                map.put(key, val);
                skipWhitespace();
                if (peekChar(',')) {
                    pos++;
                    continue;
                }
                if (peekChar('}')) {
                    pos++;
                    break;
                }
                throw new IllegalArgumentException("Expected ',' or '}' at position " + pos);
            }
            return map;
        }

        private java.util.List<Object> readArray() {
            expectChar('[');
            skipWhitespace();
            java.util.List<Object> list = new java.util.ArrayList<>();
            if (peekChar(']')) {
                pos++;
                return list;
            }
            while (true) {
                skipWhitespace();
                list.add(readValue());
                skipWhitespace();
                if (peekChar(',')) {
                    pos++;
                    continue;
                }
                if (peekChar(']')) {
                    pos++;
                    break;
                }
                throw new IllegalArgumentException("Expected ',' or ']' at position " + pos);
            }
            return list;
        }

        private String readString() {
            expectChar('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= input.length()) {
                        throw new IllegalArgumentException("Unterminated escape at position " + pos);
                    }
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > input.length()) {
                                throw new IllegalArgumentException("Malformed unicode escape at position " + pos);
                            }
                            String hex = input.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                        }
                        default -> throw new IllegalArgumentException("Invalid escape sequence: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        private Boolean readBoolean() {
            if (input.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (input.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("Expected boolean at position " + pos);
        }

        private Object readNull() {
            if (input.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new IllegalArgumentException("Expected null at position " + pos);
        }

        private Number readNumber() {
            int start = pos;
            if (input.charAt(pos) == '-') pos++;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            boolean isFloating = false;
            if (pos < input.length() && input.charAt(pos) == '.') {
                isFloating = true;
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                isFloating = true;
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) pos++;
            }
            String numStr = input.substring(start, pos);
            if (isFloating) {
                return Double.parseDouble(numStr);
            }
            long val = Long.parseLong(numStr);
            if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) {
                return (int) val;
            }
            return val;
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private void expectChar(char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' at position " + pos);
            }
            pos++;
        }

        private boolean peekChar(char c) {
            return pos < input.length() && input.charAt(pos) == c;
        }
    }
}
