package com.queueless.network;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link AnnouncementMessage} and {@link AnnouncementType}.
 */
class AnnouncementMessageTest {

    @ParameterizedTest
    @EnumSource(AnnouncementType.class)
    @DisplayName("AnnouncementType parses valid enum string names")
    void shouldParseAnnouncementTypeFromString(AnnouncementType type) {
        assertEquals(type, AnnouncementType.fromString(type.name()));
        assertEquals(type, AnnouncementType.fromString(type.name().toLowerCase()));
    }

    @Test
    @DisplayName("AnnouncementType throws on invalid or null values")
    void shouldThrowOnInvalidAnnouncementType() {
        assertThrows(IllegalArgumentException.class, () -> AnnouncementType.fromString(null));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementType.fromString("   "));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementType.fromString("NON_EXISTENT_TYPE"));
    }

    @Test
    @DisplayName("tokenCalled factory creates properly configured announcement")
    void shouldCreateTokenCalledAnnouncement() {
        AnnouncementMessage message = AnnouncementMessage.tokenCalled("REGISTRATION", "A014", "COUNTER-1");

        assertNotNull(message.getAnnouncementId());
        assertEquals(AnnouncementType.TOKEN_CALLED, message.getType());
        assertEquals("REGISTRATION", message.getServiceId());
        assertEquals("A014", message.getTokenNumber());
        assertEquals("COUNTER-1", message.getCounterId());
        assertTrue(message.getTimestamp() > 0);
        assertTrue(message.getMessage().contains("Token A014"));
        assertTrue(message.getMessage().contains("COUNTER-1"));
    }

    @Test
    @DisplayName("counterAssigned factory creates properly configured announcement")
    void shouldCreateCounterAssignedAnnouncement() {
        AnnouncementMessage message = AnnouncementMessage.counterAssigned("BILLING", "COUNTER-3", "Alice");

        assertEquals(AnnouncementType.COUNTER_ASSIGNED, message.getType());
        assertEquals("BILLING", message.getServiceId());
        assertEquals("COUNTER-3", message.getCounterId());
        assertNull(message.getTokenNumber());
        assertEquals("Alice", message.getPayloadString("staffName"));
        assertTrue(message.getMessage().contains("COUNTER-3"));
    }

    @Test
    @DisplayName("queueAnnouncement factory creates metrics announcement")
    void shouldCreateQueueAnnouncement() {
        AnnouncementMessage message = AnnouncementMessage.queueAnnouncement("CONSULTATION", 12, "C005", "Queue is moving steadily");

        assertEquals(AnnouncementType.QUEUE_ANNOUNCEMENT, message.getType());
        assertEquals("CONSULTATION", message.getServiceId());
        assertEquals("C005", message.getTokenNumber());
        assertEquals(12, message.getPayloadInt("waitingCount"));
        assertEquals("C005", message.getPayloadString("currentToken"));
        assertEquals("Queue is moving steadily", message.getMessage());
    }

    @Test
    @DisplayName("tokenServed and tokenSkipped factories create accurate notices")
    void shouldCreateTokenServedAndSkippedAnnouncements() {
        AnnouncementMessage served = AnnouncementMessage.tokenServed("PHARMACY", "P008", "COUNTER-4");
        assertEquals(AnnouncementType.TOKEN_SERVED, served.getType());
        assertEquals("P008", served.getTokenNumber());
        assertEquals("COUNTER-4", served.getCounterId());

        AnnouncementMessage skipped = AnnouncementMessage.tokenSkipped("PHARMACY", "P009", "COUNTER-4", "NO_SHOW");
        assertEquals(AnnouncementType.TOKEN_SKIPPED, skipped.getType());
        assertEquals("P009", skipped.getTokenNumber());
        assertEquals("NO_SHOW", skipped.getPayloadString("reason"));
    }

    @Test
    @DisplayName("General announcement factory preserves custom message and payload")
    void shouldCreateGeneralAnnouncement() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("noticeCode", "LUNCH_BREAK");
        payload.put("durationMinutes", 30);

        AnnouncementMessage general = AnnouncementMessage.general("Service paused for 30 minutes", payload);
        assertEquals(AnnouncementType.GENERAL_ANNOUNCEMENT, general.getType());
        assertEquals("Service paused for 30 minutes", general.getMessage());
        assertEquals("LUNCH_BREAK", general.getPayloadString("noticeCode"));
        assertEquals(30, general.getPayloadInt("durationMinutes"));
    }

    @Test
    @DisplayName("JSON round-trip preserves all fields exactly")
    void shouldSerializeAndDeserializeJson() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("key1", "value1");
        payload.put("priority", 5);

        AnnouncementMessage original = new AnnouncementMessage(
                "ann-9876",
                AnnouncementType.TOKEN_CALLED,
                1700000000000L,
                "REGISTRATION",
                "A025",
                "COUNTER-2",
                "Token A025 please proceed",
                payload
        );

        String json = original.toJson();
        assertNotNull(json);
        assertTrue(json.contains("\"announcementId\":\"ann-9876\""));
        assertTrue(json.contains("\"type\":\"TOKEN_CALLED\""));
        assertTrue(json.contains("\"tokenNumber\":\"A025\""));

        AnnouncementMessage restored = AnnouncementMessage.fromJson(json);
        assertEquals(original, restored);
        assertEquals(original.hashCode(), restored.hashCode());
        assertEquals(original.getAnnouncementId(), restored.getAnnouncementId());
        assertEquals(original.getType(), restored.getType());
        assertEquals(original.getTimestamp(), restored.getTimestamp());
        assertEquals(original.getServiceId(), restored.getServiceId());
        assertEquals(original.getTokenNumber(), restored.getTokenNumber());
        assertEquals(original.getCounterId(), restored.getCounterId());
        assertEquals(original.getMessage(), restored.getMessage());
        assertEquals(5, restored.getPayloadInt("priority"));
    }

    @Test
    @DisplayName("Byte array round-trip preserves all fields")
    void shouldSerializeAndDeserializeBytes() {
        AnnouncementMessage original = AnnouncementMessage.tokenCalled("PAYMENTS", "T100", "COUNTER-5");
        byte[] bytes = original.toBytes();
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);

        AnnouncementMessage restored = AnnouncementMessage.fromBytes(bytes);
        assertEquals(original, restored);
    }

    @Test
    @DisplayName("Deserialization throws on invalid JSON or missing type")
    void shouldThrowOnInvalidJsonDeserialization() {
        assertThrows(IllegalArgumentException.class, () -> AnnouncementMessage.fromJson(null));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementMessage.fromJson("   "));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementMessage.fromJson("{invalid-json"));
        assertThrows(IllegalArgumentException.class, () -> AnnouncementMessage.fromJson("{\"serviceId\":\"BILLING\"}")); // Missing type
    }
}
