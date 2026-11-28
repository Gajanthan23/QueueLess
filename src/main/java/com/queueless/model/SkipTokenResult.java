package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable successful SKIP_TOKEN result. Optional reason is retained locally;
 * the network payload keeps the three fields in the existing protocol contract.
 */
public record SkipTokenResult(Token token, String counterId, String reason) {
    public SkipTokenResult {
        Objects.requireNonNull(token, "token cannot be null");
        if (token.status() != TokenStatus.SKIPPED) {
            throw new IllegalArgumentException("Skipped token must have SKIPPED status");
        }
        if (counterId == null || counterId.isBlank()) {
            throw new IllegalArgumentException("counterId cannot be null or blank");
        }
        counterId = counterId.trim();
        reason = reason == null || reason.isBlank() ? null : reason.trim();
    }

    public Map<String, Object> toPayload() {
        return Map.of(
                "tokenNumber", token.tokenNumber(),
                "counterId", counterId,
                "tokenStatus", token.status().name());
    }
}
