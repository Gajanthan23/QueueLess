package com.queueless.model;

import java.util.List;
import java.util.Map;

/** Immutable GET_WAITING_QUEUE snapshot containing token numbers in FIFO order. */
public record WaitingQueueResult(String serviceId, int waitingCount, List<String> waitingTokens) {
    public WaitingQueueResult {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId cannot be null or blank");
        }
        serviceId = serviceId.trim();
        waitingTokens = List.copyOf(waitingTokens);
        if (waitingCount != waitingTokens.size()) {
            throw new IllegalArgumentException("waitingCount must match the waiting token list size");
        }
    }

    public Map<String, Object> toPayload() {
        return Map.of(
                "serviceId", serviceId,
                "waitingCount", waitingCount,
                "waitingTokens", waitingTokens);
    }
}
