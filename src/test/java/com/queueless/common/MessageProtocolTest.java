package com.queueless.common;

import com.queueless.common.MessageProtocol.FrameReader;
import com.queueless.common.MessageProtocol.ProtocolException;
import com.queueless.common.MessageProtocol.Request;
import com.queueless.common.MessageProtocol.RequestType;
import com.queueless.common.MessageProtocol.Response;
import com.queueless.common.MessageProtocol.ResponseStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link MessageProtocol} covering request/response serialization,
 * deserialization, validation, error cases, and TCP byte-stream message framing.
 */
class MessageProtocolTest {

    @Test
    @DisplayName("Request serialization and deserialization preserves all fields")
    void shouldSerializeAndDeserializeRequest() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("customerName", "Test Customer");
        payload.put("serviceId", "REGISTRATION");

        Request original = new Request("12345", RequestType.JOIN_QUEUE, payload);
        String json = MessageProtocol.serializeRequest(original);

        assertTrue(json.contains("\"requestId\":\"12345\""));
        assertTrue(json.contains("\"type\":\"JOIN_QUEUE\""));
        assertTrue(json.contains("\"customerName\":\"Test Customer\""));
        assertTrue(json.contains("\"serviceId\":\"REGISTRATION\""));

        Request parsed = MessageProtocol.deserializeRequest(json);
        assertEquals(original, parsed);
        assertEquals("12345", parsed.getRequestId());
        assertEquals(RequestType.JOIN_QUEUE, parsed.getType());
        assertEquals("Test Customer", parsed.getPayloadString("customerName"));
        assertEquals("REGISTRATION", parsed.getPayloadString("serviceId"));
    }

    @Test
    @DisplayName("Response serialization and deserialization preserves all fields")
    void shouldSerializeAndDeserializeResponse() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tokenNumber", "A025");
        payload.put("position", 5);
        payload.put("estimatedWaitingTime", 20);

        Response original = new Response(
                "12345",
                ResponseStatus.SUCCESS,
                "Successfully joined queue",
                payload
        );

        String json = MessageProtocol.serializeResponse(original);
        Response parsed = MessageProtocol.deserializeResponse(json);

        assertEquals(original, parsed);
        assertTrue(parsed.isSuccess());
        assertFalse(parsed.isError());
        assertEquals("12345", parsed.getRequestId());
        assertEquals(ResponseStatus.SUCCESS, parsed.getStatus());
        assertEquals("Successfully joined queue", parsed.getMessage());
        assertEquals("A025", parsed.getPayloadString("tokenNumber"));
        assertEquals(5, parsed.getPayloadInt("position"));
        assertEquals(20, parsed.getPayloadInt("estimatedWaitingTime"));
    }

    @Test
    @DisplayName("Deserializing multi-line formatted example request and response succeeds")
    void shouldDeserializeFormattedJsonExamples() {
        String requestJson = """
                {
                  "requestId": "12345",
                  "type": "JOIN_QUEUE",
                  "payload": {
                    "customerName": "Test Customer",
                    "serviceId": "REGISTRATION"
                  }
                }
                """;
        Request request = MessageProtocol.deserializeRequest(requestJson);
        assertEquals("12345", request.getRequestId());
        assertEquals(RequestType.JOIN_QUEUE, request.getType());
        assertEquals("Test Customer", request.getPayloadString("customerName"));
        assertEquals("REGISTRATION", request.getPayloadString("serviceId"));

        String responseJson = """
                {
                  "requestId": "12345",
                  "status": "SUCCESS",
                  "message": "Successfully joined queue",
                  "payload": {
                    "tokenNumber": "A025",
                    "position": 5,
                    "estimatedWaitingTime": 20,
                    "waitingTokens": ["A021", "A022", "A023", "A024", "A025"]
                  }
                }
                """;
        Response response = MessageProtocol.deserializeResponse(responseJson);
        assertEquals("12345", response.getRequestId());
        assertEquals(ResponseStatus.SUCCESS, response.getStatus());
        assertEquals("A025", response.getPayloadString("tokenNumber"));
        assertEquals(5, response.getPayloadInt("position"));
        assertEquals(20, response.getPayloadInt("estimatedWaitingTime"));
        assertEquals(List.of("A021", "A022", "A023", "A024", "A025"), response.getPayload().get("waitingTokens"));
    }

    @Test
    @DisplayName("Invalid JSON inputs throw ProtocolException")
    void shouldRejectInvalidJson() {
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeRequest(null));
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeRequest("   "));
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeRequest("{unquotedKey: 123}"));
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeRequest("{\"requestId\":\"1\",\"type\":\"PING\""));
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeRequest("[\"not\", \"an\", \"object\"]"));
        assertThrows(ProtocolException.class, () -> MessageProtocol.deserializeResponse("{\"requestId\":\"1\",\"status\":\"SUCCESS\",\"message\":\"ok\"} trailing"));
    }

    @Test
    @DisplayName("Missing required fields in Request or Response throw ProtocolException")
    void shouldRejectMissingRequiredFields() {
        // Missing requestId
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeRequest("{\"type\":\"JOIN_QUEUE\",\"payload\":{}}"));

        // Blank requestId
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeRequest("{\"requestId\":\"  \",\"type\":\"JOIN_QUEUE\",\"payload\":{}}"));

        // Missing type
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeRequest("{\"requestId\":\"12345\",\"payload\":{}}"));

        // Missing status in response
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeResponse("{\"requestId\":\"12345\",\"message\":\"Done\"}"));

        // Missing message in response
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeResponse("{\"requestId\":\"12345\",\"status\":\"SUCCESS\"}"));

        // Missing required payload fields for JOIN_QUEUE
        Request incompleteJoin = new Request("12345", RequestType.JOIN_QUEUE, Map.of("customerName", "Alice"));
        assertThrows(ProtocolException.class, () -> MessageProtocol.validateRequestPayload(incompleteJoin));
    }

    @Test
    @DisplayName("Invalid request types and response statuses throw ProtocolException")
    void shouldRejectInvalidRequestTypesAndStatuses() {
        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeRequest("{\"requestId\":\"12345\",\"type\":\"UNKNOWN_ACTION\",\"payload\":{}}"));

        assertThrows(ProtocolException.class, () ->
                MessageProtocol.deserializeResponse("{\"requestId\":\"12345\",\"status\":\"INVALID_STATUS\",\"message\":\"Failed\"}"));
    }

    @Test
    @DisplayName("FrameReader reassembles partial byte chunks and preserves coalesced frames")
    void shouldHandlePartialAndCoalescedFrames() throws IOException {
        Request req1 = new Request("req-1", RequestType.GET_QUEUE_POSITION, Map.of("tokenNumber", "A001"));
        Request req2 = new Request("req-2", RequestType.CALL_NEXT_TOKEN, Map.of("serviceId", "REGISTRATION", "counterId", "C1"));

        String combinedFrames = MessageProtocol.serializeFramedRequest(req1) + MessageProtocol.serializeFramedRequest(req2);
        byte[] allBytes = combinedFrames.getBytes(StandardCharsets.UTF_8);

        // InputStream that returns at most 5 bytes per read() call to simulate extreme TCP fragmentation
        InputStream fragmentedStream = new InputStream() {
            private int index = 0;

            @Override
            public int read() {
                return index < allBytes.length ? (allBytes[index++] & 0xFF) : -1;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                if (index >= allBytes.length) {
                    return -1;
                }
                int count = Math.min(5, Math.min(len, allBytes.length - index));
                System.arraycopy(allBytes, index, b, off, count);
                index += count;
                return count;
            }
        };

        FrameReader reader = new FrameReader(fragmentedStream);
        String frame1 = reader.readFrame();
        String frame2 = reader.readFrame();
        String eofFrame = reader.readFrame();

        assertEquals( req1, MessageProtocol.deserializeRequest(frame1));
        assertEquals( req2, MessageProtocol.deserializeRequest(frame2));
        assertNull(eofFrame);
    }

    @Test
    @DisplayName("FrameReader throws IOException on truncated frame without newline before EOF")
    void shouldFailOnTruncatedFrameAtEof() {
        byte[] truncated = "{\"requestId\":\"123\",\"type\":\"PING\"}".getBytes(StandardCharsets.UTF_8);
        FrameReader reader = new FrameReader(new ByteArrayInputStream(truncated));
        assertThrows(IOException.class, reader::readFrame);
    }
}
