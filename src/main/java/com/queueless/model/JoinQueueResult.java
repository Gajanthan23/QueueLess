package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/**
 * Snapshot taken atomically when a customer joins. Waiting time is in minutes;
 * position is one-based. Later queue changes do not modify this result.
 */
public record JoinQueueResult(Token token, int position, int estimatedWaitingTime) {
    public JoinQueueResult {
        Objects.requireNonNull(token, "token cannot be null");
        if (position < 1 || estimatedWaitingTime < 0) {
            throw new IllegalArgumentException("Position must be positive and waiting time non-negative");
        }
    }

    /** Payload for MessageProtocol.Response.success; transport remains server-owned. */
    public Map<String, Object> toPayload() {
        return Map.of(
                "tokenNumber", token.tokenNumber(),
                "serviceId", token.serviceId(),
                "position", position,
                "estimatedWaitingTime", estimatedWaitingTime);
    }
}
