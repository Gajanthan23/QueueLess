package com.queueless.common;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Defines the shared TCP communication protocol for the QueueLess system.
 * <p>
 * The protocol uses UTF-8 encoded JSON messages framed by a newline delimiter ({@code '\n'}).
 * Because TCP is a continuous byte stream, messages must be framed and read using
 * {@link FrameReader} (or newline-aware buffered stream readers) rather than assuming a single
 * socket read operation returns one complete JSON payload.
 * </p>
 */
public final class MessageProtocol {

    /**
     * Delimiter byte/character separating consecutive JSON frames over a TCP stream.
     */
    public static final char MESSAGE_DELIMITER = '\n';

    /**
     * Maximum allowed size (in bytes) of a single framed message (64 KiB) to prevent memory exhaustion.
     */
    public static final int MAX_FRAME_SIZE_BYTES = 65_536;

    // Standard error message constants
    public static final String ERR_EMPTY_MESSAGE = "Message payload cannot be null or blank";
    public static final String ERR_INVALID_JSON = "Invalid JSON message format";
    public static final String ERR_MISSING_REQUIRED_FIELD = "Missing required protocol field";
    public static final String ERR_INVALID_REQUEST_TYPE = "Unsupported or invalid request type";
    public static final String ERR_INVALID_RESPONSE_STATUS = "Unsupported or invalid response status";
    public static final String ERR_INVALID_PAYLOAD = "Protocol payload must be a valid JSON object";
    public static final String ERR_FRAME_TOO_LARGE = "Message frame exceeds maximum allowed size of " + MAX_FRAME_SIZE_BYTES + " bytes";

    private MessageProtocol() {
        // Utility class
    }

    /**
     * Supported request operation types in the QueueLess TCP protocol.
     */
    public enum RequestType {
        // Customer operations
        JOIN_QUEUE,
        GET_TOKEN_INFO,
        GET_QUEUE_POSITION,
        GET_ESTIMATED_WAIT_TIME,
        GET_QUEUE_STATUS,

        // Staff operations
        GET_WAITING_QUEUE,
        CALL_NEXT_TOKEN,
        MARK_TOKEN_SERVED,
        SKIP_TOKEN,

        // Connectivity / diagnostic operations
        PING;

        /**
         * Parses a string into a {@link RequestType}, throwing {@link ProtocolException} if invalid.
         *
         * @param value string representation of the request type
         * @return matching {@link RequestType}
         */
        public static RequestType fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": type");
            }
            try {
                return RequestType.valueOf(value.trim());
            } catch (IllegalArgumentException ex) {
                throw new ProtocolException(ERR_INVALID_REQUEST_TYPE + ": " + value, ex);
            }
        }
    }

    /**
     * Supported response statuses in the QueueLess TCP protocol.
     */
    public enum ResponseStatus {
        SUCCESS,
        ERROR;

        /**
         * Parses a string into a {@link ResponseStatus}, throwing {@link ProtocolException} if invalid.
         *
         * @param value string representation of the response status
         * @return matching {@link ResponseStatus}
         */
        public static ResponseStatus fromString(String value) {
            if (value == null || value.isBlank()) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": status");
            }
            try {
                return ResponseStatus.valueOf(value.trim());
            } catch (IllegalArgumentException ex) {
                throw new ProtocolException(ERR_INVALID_RESPONSE_STATUS + ": " + value, ex);
            }
        }
    }

    /**
     * Exception thrown when a protocol message fails parsing, validation, or framing rules.
     */
    public static class ProtocolException extends RuntimeException {
        public ProtocolException(String message) {
            super(message);
        }

        public ProtocolException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Generates a unique request identifier.
     *
     * @return unique request ID string
     */
    public static String generateRequestId() {
        return UUID.randomUUID().toString();
    }

    /**
     * Represents an immutable client-to-server TCP request message.
     */
    public static final class Request {
        private final String requestId;
        private final RequestType type;
        private final Map<String, Object> payload;

        /**
         * Creates a validated protocol request with an automatically generated request ID.
         *
         * @param type    the request operation type
         * @param payload the request payload entries (may be null or empty)
         */
        public Request(RequestType type, Map<String, Object> payload) {
            this(generateRequestId(), type, payload);
        }

        /**
         * Creates a validated protocol request.
         *
         * @param requestId unique identifier correlating request and response
         * @param type      the request operation type
         * @param payload   the request payload entries (may be null or empty)
         */
        public Request(String requestId, RequestType type, Map<String, Object> payload) {
            if (requestId == null || requestId.isBlank()) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": requestId");
            }
            if (type == null) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": type");
            }
            this.requestId = requestId.trim();
            this.type = type;
            this.payload = payload == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
        }

        public String getRequestId() {
            return requestId;
        }

        public RequestType getType() {
            return type;
        }

        public Map<String, Object> getPayload() {
            return payload;
        }

        public String getPayloadString(String key) {
            Object value = payload.get(key);
            return value == null ? null : String.valueOf(value);
        }

        public Integer getPayloadInt(String key) {
            Object value = payload.get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ex) {
                throw new ProtocolException("Payload field '" + key + "' is not a valid integer: " + value, ex);
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Request that)) return false;
            return Objects.equals(requestId, that.requestId)
                    && type == that.type
                    && Objects.equals(payload, that.payload);
        }

        @Override
        public int hashCode() {
            return Objects.hash(requestId, type, payload);
        }

        @Override
        public String toString() {
            return serializeRequest(this);
        }
    }

    /**
     * Represents an immutable server-to-client TCP response message.
     */
    public static final class Response {
        private final String requestId;
        private final ResponseStatus status;
        private final String message;
        private final Map<String, Object> payload;

        /**
         * Creates a validated protocol response.
         *
         * @param requestId identifier of the originating request
         * @param status    execution status ({@link ResponseStatus#SUCCESS} or {@link ResponseStatus#ERROR})
         * @param message   human-readable summary or error message
         * @param payload   response payload data (may be null or empty)
         */
        public Response(String requestId, ResponseStatus status, String message, Map<String, Object> payload) {
            if (requestId == null || requestId.isBlank()) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": requestId");
            }
            if (status == null) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": status");
            }
            if (message == null) {
                throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": message");
            }
            this.requestId = requestId.trim();
            this.status = status;
            this.message = message;
            this.payload = payload == null
                    ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
        }

        public static Response success(String requestId, String message, Map<String, Object> payload) {
            return new Response(requestId, ResponseStatus.SUCCESS, message, payload);
        }

        public static Response error(String requestId, String message) {
            return new Response(requestId, ResponseStatus.ERROR, message, Collections.emptyMap());
        }

        public static Response error(String requestId, String message, Map<String, Object> payload) {
            return new Response(requestId, ResponseStatus.ERROR, message, payload);
        }

        public String getRequestId() {
            return requestId;
        }

        public ResponseStatus getStatus() {
            return status;
        }

        public String getMessage() {
            return message;
        }

        public Map<String, Object> getPayload() {
            return payload;
        }

        public boolean isSuccess() {
            return status == ResponseStatus.SUCCESS;
        }

        public boolean isError() {
            return status == ResponseStatus.ERROR;
        }

        public String getPayloadString(String key) {
            Object value = payload.get(key);
            return value == null ? null : String.valueOf(value);
        }

        public Integer getPayloadInt(String key) {
            Object value = payload.get(key);
            if (value == null) {
                return null;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ex) {
                throw new ProtocolException("Payload field '" + key + "' is not a valid integer: " + value, ex);
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Response that)) return false;
            return Objects.equals(requestId, that.requestId)
                    && status == that.status
                    && Objects.equals(message, that.message)
                    && Objects.equals(payload, that.payload);
        }

        @Override
        public int hashCode() {
            return Objects.hash(requestId, status, message, payload);
        }

        @Override
        public String toString() {
            return serializeResponse(this);
        }
    }

    /**
     * Validates that a request contains the required payload fields for its {@link RequestType}.
     *
     * @param request the request to validate
     * @throws ProtocolException if required payload fields are missing or blank
     */
    public static void validateRequestPayload(Request request) {
        if (request == null) {
            throw new ProtocolException(ERR_EMPTY_MESSAGE);
        }
        switch (request.getType()) {
            case JOIN_QUEUE -> {
                requireNonBlankPayload(request, "customerName");
                requireNonBlankPayload(request, "serviceId");
            }
            case GET_TOKEN_INFO, GET_QUEUE_POSITION -> requireNonBlankPayload(request, "tokenNumber");
            case GET_ESTIMATED_WAIT_TIME -> {
                String tokenNumber = request.getPayloadString("tokenNumber");
                String serviceId = request.getPayloadString("serviceId");
                if ((tokenNumber == null || tokenNumber.isBlank()) && (serviceId == null || serviceId.isBlank())) {
                    throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": payload.tokenNumber or payload.serviceId");
                }
            }
            case GET_QUEUE_STATUS, GET_WAITING_QUEUE -> requireNonBlankPayload(request, "serviceId");
            case CALL_NEXT_TOKEN -> {
                requireNonBlankPayload(request, "serviceId");
                requireNonBlankPayload(request, "counterId");
            }
            case MARK_TOKEN_SERVED, SKIP_TOKEN -> {
                requireNonBlankPayload(request, "tokenNumber");
                requireNonBlankPayload(request, "counterId");
            }
            case PING -> {
                // No required payload fields
            }
        }
    }

    private static void requireNonBlankPayload(Request request, String fieldName) {
        String value = request.getPayloadString(fieldName);
        if (value == null || value.isBlank()) {
            throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": payload." + fieldName);
        }
    }

    /**
     * Serializes a {@link Request} into a single-line JSON string (without trailing newline).
     *
     * @param request the request to serialize
     * @return JSON string representation
     */
    public static String serializeRequest(Request request) {
        if (request == null) {
            throw new ProtocolException(ERR_EMPTY_MESSAGE);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("requestId", request.getRequestId());
        root.put("type", request.getType().name());
        root.put("payload", request.getPayload());
        return JsonCodec.stringify(root);
    }

    /**
     * Serializes a {@link Request} and appends the newline frame delimiter ({@code '\n'}).
     *
     * @param request the request to serialize and frame
     * @return newline-delimited JSON string
     */
    public static String serializeFramedRequest(Request request) {
        return frameMessage(serializeRequest(request));
    }

    /**
     * Deserializes a JSON string into a validated {@link Request}.
     *
     * @param json JSON string representing a request
     * @return parsed and validated {@link Request}
     */
    public static Request deserializeRequest(String json) {
        Map<String, Object> root = parseRootObject(json);
        String requestId = requireStringField(root, "requestId");
        String typeStr = requireStringField(root, "type");
        RequestType type = RequestType.fromString(typeStr);
        Map<String, Object> payload = extractPayloadMap(root);
        return new Request(requestId, type, payload);
    }

    /**
     * Serializes a {@link Response} into a single-line JSON string (without trailing newline).
     *
     * @param response the response to serialize
     * @return JSON string representation
     */
    public static String serializeResponse(Response response) {
        if (response == null) {
            throw new ProtocolException(ERR_EMPTY_MESSAGE);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("requestId", response.getRequestId());
        root.put("status", response.getStatus().name());
        root.put("message", response.getMessage());
        root.put("payload", response.getPayload());
        return JsonCodec.stringify(root);
    }

    /**
     * Serializes a {@link Response} and appends the newline frame delimiter ({@code '\n'}).
     *
     * @param response the response to serialize and frame
     * @return newline-delimited JSON string
     */
    public static String serializeFramedResponse(Response response) {
        return frameMessage(serializeResponse(response));
    }

    /**
     * Deserializes a JSON string into a validated {@link Response}.
     *
     * @param json JSON string representing a response
     * @return parsed and validated {@link Response}
     */
    public static Response deserializeResponse(String json) {
        Map<String, Object> root = parseRootObject(json);
        String requestId = requireStringField(root, "requestId");
        String statusStr = requireStringField(root, "status");
        ResponseStatus status = ResponseStatus.fromString(statusStr);
        String message = requireStringFieldAllowEmpty(root, "message");
        Map<String, Object> payload = extractPayloadMap(root);
        return new Response(requestId, status, message, payload);
    }

    /**
     * Frames a single-line JSON string with the protocol newline delimiter.
     *
     * @param json single-line JSON string
     * @return framed JSON string ending with {@code '\n'}
     */
    public static String frameMessage(String json) {
        if (json == null || json.isBlank()) {
            throw new ProtocolException(ERR_EMPTY_MESSAGE);
        }
        String trimmed = json.trim();
        if (trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
            throw new ProtocolException("Unescaped newline characters are not permitted inside a single-line JSON frame");
        }
        String framed = trimmed + MESSAGE_DELIMITER;
        if (framed.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_SIZE_BYTES) {
            throw new ProtocolException(ERR_FRAME_TOO_LARGE);
        }
        return framed;
    }

    /**
     * Writes a framed JSON message to an {@link OutputStream} in UTF-8 and flushes the stream.
     *
     * @param outputStream destination stream
     * @param jsonMessage  single-line JSON string (with or without trailing newline)
     * @throws IOException if an I/O error occurs while writing
     */
    public static void writeFramedMessage(OutputStream outputStream, String jsonMessage) throws IOException {
        Objects.requireNonNull(outputStream, "outputStream cannot be null");
        String framed = frameMessage(jsonMessage);
        outputStream.write(framed.getBytes(StandardCharsets.UTF_8));
        outputStream.flush();
    }

    /**
     * Stateful newline-delimited UTF-8 frame reader over a TCP {@link InputStream}.
     * <p>
     * Handles partial TCP reads (messages split across multiple network packets) as well as
     * coalesced TCP reads (multiple messages arriving in a single packet) without losing bytes.
     * </p>
     */
    public static final class FrameReader {
        private final InputStream inputStream;
        private final byte[] readBuffer = new byte[4096];
        private int bufferOffset = 0;
        private int bufferLimit = 0;

        public FrameReader(InputStream inputStream) {
            this.inputStream = Objects.requireNonNull(inputStream, "inputStream cannot be null");
        }

        /**
         * Reads the next newline-delimited UTF-8 message frame from the underlying stream.
         *
         * @return the decoded UTF-8 message string (without the trailing newline),
         *         or {@code null} if clean end-of-stream (EOF) is reached before any bytes are read
         * @throws IOException       if an I/O error, timeout, or unexpected mid-frame disconnect occurs
         * @throws ProtocolException if the incoming frame exceeds {@link #MAX_FRAME_SIZE_BYTES}
         */
        public String readFrame() throws IOException {
            ByteArrayOutputStream frameBytes = new ByteArrayOutputStream(256);
            while (true) {
                if (bufferOffset >= bufferLimit) {
                    int bytesRead = inputStream.read(readBuffer);
                    if (bytesRead == -1) {
                        if (frameBytes.size() == 0) {
                            return null;
                        }
                        throw new IOException("Unexpected end of TCP stream before message delimiter ('\\n')");
                    }
                    bufferOffset = 0;
                    bufferLimit = bytesRead;
                }

                while (bufferOffset < bufferLimit) {
                    byte b = readBuffer[bufferOffset++];
                    if (b == (byte) MESSAGE_DELIMITER) {
                        byte[] raw = frameBytes.toByteArray();
                        int length = raw.length;
                        if (length > 0 && raw[length - 1] == '\r') {
                            length--;
                        }
                        return new String(raw, 0, length, StandardCharsets.UTF_8);
                    }
                    frameBytes.write(b);
                    if (frameBytes.size() > MAX_FRAME_SIZE_BYTES) {
                        throw new ProtocolException(ERR_FRAME_TOO_LARGE);
                    }
                }
            }
        }
    }

    private static Map<String, Object> parseRootObject(String json) {
        if (json == null || json.isBlank()) {
            throw new ProtocolException(ERR_EMPTY_MESSAGE);
        }
        Object parsed = JsonCodec.parse(json.trim());
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new ProtocolException(ERR_INVALID_JSON + ": root element must be a JSON object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> typedMap = (Map<String, Object>) map;
        return typedMap;
    }

    private static String requireStringField(Map<String, Object> map, String field) {
        if (!map.containsKey(field) || map.get(field) == null) {
            throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": " + field);
        }
        Object value = map.get(field);
        if (!(value instanceof String str) || str.isBlank()) {
            throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": " + field + " must be a non-blank string");
        }
        return str.trim();
    }

    private static String requireStringFieldAllowEmpty(Map<String, Object> map, String field) {
        if (!map.containsKey(field) || map.get(field) == null) {
            throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": " + field);
        }
        Object value = map.get(field);
        if (!(value instanceof String str)) {
            throw new ProtocolException(ERR_MISSING_REQUIRED_FIELD + ": " + field + " must be a string");
        }
        return str;
    }

    private static Map<String, Object> extractPayloadMap(Map<String, Object> root) {
        if (!root.containsKey("payload") || root.get("payload") == null) {
            return Collections.emptyMap();
        }
        Object payloadObj = root.get("payload");
        if (!(payloadObj instanceof Map<?, ?> payloadMap)) {
            throw new ProtocolException(ERR_INVALID_PAYLOAD);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> typedPayload = (Map<String, Object>) payloadMap;
        return typedPayload;
    }

    /**
     * Lightweight, dependency-free RFC 8259 JSON parser and serializer for QueueLess messages.
     */
    static final class JsonCodec {
        private final String input;
        private int pos;

        private JsonCodec(String input) {
            this.input = input;
            this.pos = 0;
        }

        static Object parse(String json) {
            JsonCodec codec = new JsonCodec(json);
            codec.skipWhitespace();
            Object value = codec.readValue();
            codec.skipWhitespace();
            if (codec.pos < codec.input.length()) {
                throw new ProtocolException(ERR_INVALID_JSON + " at position " + codec.pos);
            }
            return value;
        }

        static String stringify(Object value) {
            StringBuilder sb = new StringBuilder(128);
            writeJsonValue(sb, value);
            return sb.toString();
        }

        private static void writeJsonValue(StringBuilder sb, Object value) {
            if (value == null) {
                sb.append("null");
            } else if (value instanceof String str) {
                writeJsonString(sb, str);
            } else if (value instanceof Number || value instanceof Boolean) {
                sb.append(value);
            } else if (value instanceof Enum<?> enumVal) {
                writeJsonString(sb, enumVal.name());
            } else if (value instanceof Map<?, ?> map) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    writeJsonString(sb, String.valueOf(entry.getKey()));
                    sb.append(':');
                    writeJsonValue(sb, entry.getValue());
                }
                sb.append('}');
            } else if (value instanceof Iterable<?> iterable) {
                sb.append('[');
                boolean first = true;
                for (Object item : iterable) {
                    if (!first) {
                        sb.append(',');
                    }
                    first = false;
                    writeJsonValue(sb, item);
                }
                sb.append(']');
            } else {
                writeJsonString(sb, String.valueOf(value));
            }
        }

        private static void writeJsonString(StringBuilder sb, String str) {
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
                throw new ProtocolException(ERR_INVALID_JSON + ": unexpected end of input");
            }
            char ch = input.charAt(pos);
            return switch (ch) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't', 'f' -> readBoolean();
                case 'n' -> readNull();
                default -> {
                    if (ch == '-' || (ch >= '0' && ch <= '9')) {
                        yield readNumber();
                    }
                    throw new ProtocolException(ERR_INVALID_JSON + ": unexpected character '" + ch + "' at position " + pos);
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
                    throw new ProtocolException(ERR_INVALID_JSON + ": expected string key at position " + pos);
                }
                String key = readString();
                skipWhitespace();
                expectChar(':');
                skipWhitespace();
                Object value = readValue();
                map.put(key, value);
                skipWhitespace();
                if (peekChar(',')) {
                    pos++;
                    continue;
                }
                if (peekChar('}')) {
                    pos++;
                    break;
                }
                throw new ProtocolException(ERR_INVALID_JSON + ": expected ',' or '}' at position " + pos);
            }
            return map;
        }

        private List<Object> readArray() {
            expectChar('[');
            skipWhitespace();
            List<Object> list = new ArrayList<>();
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
                throw new ProtocolException(ERR_INVALID_JSON + ": expected ',' or ']' at position " + pos);
            }
            return list;
        }

        private String readString() {
            expectChar('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char ch = input.charAt(pos++);
                if (ch == '"') {
                    return sb.toString();
                }
                if (ch < 0x20) {
                    throw new ProtocolException(ERR_INVALID_JSON + ": unescaped control character in string");
                }
                if (ch == '\\') {
                    if (pos >= input.length()) {
                        throw new ProtocolException(ERR_INVALID_JSON + ": incomplete escape sequence");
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
                                throw new ProtocolException(ERR_INVALID_JSON + ": incomplete unicode escape");
                            }
                            String hex = input.substring(pos, pos + 4);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException ex) {
                                throw new ProtocolException(ERR_INVALID_JSON + ": invalid unicode escape \\u" + hex, ex);
                            }
                            pos += 4;
                        }
                        default -> throw new ProtocolException(ERR_INVALID_JSON + ": invalid escape character '\\" + esc + "'");
                    }
                } else {
                    sb.append(ch);
                }
            }
            throw new ProtocolException(ERR_INVALID_JSON + ": unterminated string literal");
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
            throw new ProtocolException(ERR_INVALID_JSON + ": invalid boolean token at position " + pos);
        }

        private Object readNull() {
            if (input.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new ProtocolException(ERR_INVALID_JSON + ": invalid null token at position " + pos);
        }

        private Number readNumber() {
            int start = pos;
            if (peekChar('-')) {
                pos++;
            }
            if (pos >= input.length() || !Character.isDigit(input.charAt(pos))) {
                throw new ProtocolException(ERR_INVALID_JSON + ": invalid number at position " + start);
            }
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            boolean isFloatingPoint = false;
            if (peekChar('.')) {
                isFloatingPoint = true;
                pos++;
                if (pos >= input.length() || !Character.isDigit(input.charAt(pos))) {
                    throw new ProtocolException(ERR_INVALID_JSON + ": invalid fractional number at position " + start);
                }
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                isFloatingPoint = true;
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                    pos++;
                }
                if (pos >= input.length() || !Character.isDigit(input.charAt(pos))) {
                    throw new ProtocolException(ERR_INVALID_JSON + ": invalid exponent in number at position " + start);
                }
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            String token = input.substring(start, pos);
            try {
                if (isFloatingPoint) {
                    return Double.parseDouble(token);
                }
                long longVal = Long.parseLong(token);
                if (longVal >= Integer.MIN_VALUE && longVal <= Integer.MAX_VALUE) {
                    return (int) longVal;
                }
                return longVal;
            } catch (NumberFormatException ex) {
                throw new ProtocolException(ERR_INVALID_JSON + ": invalid number '" + token + "'", ex);
            }
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char ch = input.charAt(pos);
                if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private boolean peekChar(char expected) {
            return pos < input.length() && input.charAt(pos) == expected;
        }

        private void expectChar(char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new ProtocolException(ERR_INVALID_JSON + ": expected '" + expected + "' at position " + pos);
            }
            pos++;
        }
    }
}
