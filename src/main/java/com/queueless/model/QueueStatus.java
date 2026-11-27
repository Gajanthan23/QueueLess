package com.queueless.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable GET_QUEUE_STATUS snapshot. currentToken is the most recently called
 * token that is still active, or null when no active calls remain. With multiple
 * counters it is the latest active call, not all assignments or the waiting head.
 */
public record QueueStatus(String serviceId, int waitingCount, String currentToken) {
    public QueueStatus {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId cannot be null or blank");
        }
        serviceId = serviceId.trim();
        if (waitingCount < 0) {
            throw new IllegalArgumentException("waitingCount cannot be negative");
        }
        if (currentToken != null) {
            if (currentToken.isBlank()) {
                throw new IllegalArgumentException("currentToken cannot be blank");
            }
            currentToken = currentToken.trim();
        }
    }

    /** Uses a null-tolerant immutable map so the protocol preserves currentToken: null. */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serviceId", serviceId);
        payload.put("waitingCount", waitingCount);
        payload.put("currentToken", currentToken);
        return Collections.unmodifiableMap(payload);
    }
}
