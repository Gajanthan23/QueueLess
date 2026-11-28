package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/** Immutable successful MARK_TOKEN_SERVED result. */
public record MarkTokenServedResult(Token token, String counterId) {
    public MarkTokenServedResult {
        Objects.requireNonNull(token, "token cannot be null");
        if (token.status() != TokenStatus.SERVED) {
            throw new IllegalArgumentException("Completed token must have SERVED status");
        }
        if (counterId == null || counterId.isBlank()) {
            throw new IllegalArgumentException("counterId cannot be null or blank");
        }
        counterId = counterId.trim();
    }

    public Map<String, Object> toPayload() {
        return Map.of(
                "tokenNumber", token.tokenNumber(),
                "counterId", counterId,
                "tokenStatus", token.status().name());
    }
}
