package com.queueless.network;

/**
 * Enumeration of supported notification announcement types distributed over UDP Multicast.
 */
public enum AnnouncementType {

    /**
     * Broadcast when service staff calls the next customer token to a counter.
     */
    TOKEN_CALLED,

    /**
     * Broadcast when a service counter is assigned, opened, or changed for a specific service queue.
     */
    COUNTER_ASSIGNED,

    /**
     * Broadcast periodic or event-driven queue metrics (e.g. current waiting count, estimated wait time).
     */
    QUEUE_ANNOUNCEMENT,

    /**
     * Broadcast when service for a token has been completed at a counter.
     */
    TOKEN_SERVED,

    /**
     * Broadcast when a called token is skipped due to a no-show or customer absence.
     */
    TOKEN_SKIPPED,

    /**
     * General administrative or emergency announcement broadcast to all waiting customers.
     */
    GENERAL_ANNOUNCEMENT;

    /**
     * Parses a string into an {@link AnnouncementType}, returning a matching enum value.
     *
     * @param value string name of the announcement type
     * @return matching {@link AnnouncementType}
     * @throws IllegalArgumentException if value is null, blank, or unsupported
     */
    public static AnnouncementType fromString(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Announcement type string cannot be null or blank");
        }
        try {
            return AnnouncementType.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown announcement type: " + value, ex);
        }
    }
}
