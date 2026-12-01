package com.queueless.network.multicast;

import com.queueless.network.multicast.AnnouncementMessage.AnnouncementType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link AnnouncementMessage} serialization, deserialization, and validation.
 */
class AnnouncementMessageTest {

    @Test
    @DisplayName("TOKEN_CALLED announcement serializes and deserializes cleanly")
    void shouldSerializeAndDeserializeTokenCalledAnnouncement() {
        AnnouncementMessage original = AnnouncementMessage.tokenCalled("A025", "REGISTRATION", "COUNTER_2");
        String json = original.toJson();

        assertTrue(json.contains("\"type\":\"TOKEN_CALLED\""));
        assertTrue(json.contains("\"tokenNumber\":\"A025\""));
        assertTrue(json.contains("\"serviceId\":\"REGISTRATION\""));
        assertTrue(json.contains("\"counterId\":\"COUNTER_2\""));

        AnnouncementMessage parsed = AnnouncementMessage.fromJson(json);
        assertEquals(original, parsed);
        assertEquals(AnnouncementType.TOKEN_CALLED, parsed.getType());
        assertEquals("A025", parsed.getTokenNumber());
        assertEquals("REGISTRATION", parsed.getServiceId());
        assertEquals("COUNTER_2", parsed.getCounterId());
    }

    @Test
    @DisplayName("COUNTER_ASSIGNED announcement serializes and deserializes cleanly")
    void shouldSerializeAndDeserializeCounterAssignedAnnouncement() {
        AnnouncementMessage original = AnnouncementMessage.counterAssigned("B010", "CASHIER", "COUNTER_1");
        String json = original.toJson();

        AnnouncementMessage parsed = AnnouncementMessage.fromJson(json);
        assertEquals(original, parsed);
        assertEquals(AnnouncementType.COUNTER_ASSIGNED, parsed.getType());
        assertEquals("B010", parsed.getTokenNumber());
        assertEquals("CASHIER", parsed.getServiceId());
        assertEquals("COUNTER_1", parsed.getCounterId());
    }

    @Test
    @DisplayName("Formatted multi-line JSON example deserializes accurately")
    void shouldParseMultiLineFormattedJson() {
        String formatted = """
                {
                  "type": "TOKEN_CALLED",
                  "tokenNumber": "A025",
                  "serviceId": "REGISTRATION",
                  "counterId": "COUNTER_2"
                }
                """;
        AnnouncementMessage parsed = AnnouncementMessage.fromJson(formatted);
        assertEquals(AnnouncementType.TOKEN_CALLED, parsed.getType());
        assertEquals("A025", parsed.getTokenNumber());
        assertEquals("REGISTRATION", parsed.getServiceId());
        assertEquals("COUNTER_2", parsed.getCounterId());
        assertTrue(AnnouncementMessage.isValidJson(formatted));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "not-json",
            "[\"array\"]",
            "{\"type\":\"TOKEN_CALLED\",\"tokenNumber\":\"A025\",\"serviceId\":\"REGISTRATION\"}",
            "{\"type\":\"UNKNOWN_EVENT\",\"tokenNumber\":\"A025\",\"serviceId\":\"REGISTRATION\",\"counterId\":\"COUNTER_2\"}",
            "{\"type\":\"TOKEN_CALLED\",\"tokenNumber\":\"   \",\"serviceId\":\"REGISTRATION\",\"counterId\":\"COUNTER_2\"}",
            "{\"type\":\"TOKEN_CALLED\",\"tokenNumber\":\"A025\",\"serviceId\":\"REGISTRATION\",\"counterId\":123}",
            "{\"type\":\"TOKEN_CALLED\",\"tokenNumber\":\"A025\",\"serviceId\":\"REGISTRATION\",\"counterId\":\"COUNTER_2\""
    })
    @DisplayName("Invalid announcement JSON strings are rejected")
    void shouldRejectInvalidAnnouncementJson(String invalidJson) {
        assertFalse(AnnouncementMessage.isValidJson(invalidJson));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementMessage.fromJson(invalidJson));
    }

    @Test
    @DisplayName("Constructor rejects null or blank fields")
    void shouldRejectNullOrBlankConstructorFields() {
        assertThrows(IllegalArgumentException.class,
                () -> new AnnouncementMessage(null, "A001", "REGISTRATION", "C1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AnnouncementMessage(AnnouncementType.TOKEN_CALLED, " ", "REGISTRATION", "C1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AnnouncementMessage(AnnouncementType.TOKEN_CALLED, "A001", null, "C1"));
        assertThrows(IllegalArgumentException.class,
                () -> new AnnouncementMessage(AnnouncementType.TOKEN_CALLED, "A001", "REGISTRATION", ""));
    }
}
