package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/** Immutable successful CALL_NEXT_TOKEN result including the assigned counter. */
public record CallNextTokenResult(Token token, String counterId) {
    public CallNextTokenResult {
        Objects.requireNonNull(token, "token cannot be null");
        if (token.status() != TokenStatus.CALLED) {
            throw new IllegalArgumentException("Called token must have CALLED status");
        }
        if (counterId == null || counterId.isBlank()) {
            throw new IllegalArgumentException("counterId cannot be null or blank");
        }
        counterId = counterId.trim();
    }

    public Map<String, Object> toPayload() {
        return Map.of(
                "serviceId", token.serviceId(),
                "counterId", counterId,
                "calledToken", token.tokenNumber());
    }
}
