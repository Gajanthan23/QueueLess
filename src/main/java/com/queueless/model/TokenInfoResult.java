package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable GET_TOKEN_INFO snapshot for a waiting token.
 * Position is one-based and reflects the queue when the lookup was performed.
 * Non-waiting status/position semantics will be added with staff lifecycle features.
 */
public record TokenInfoResult(Token token, int position) {
    public TokenInfoResult {
        Objects.requireNonNull(token, "token cannot be null");
        if (token.status() != TokenStatus.WAITING || position < 1) {
            throw new IllegalArgumentException("Token info requires a waiting token and positive position");
        }
    }

    /** Matches the GET_TOKEN_INFO payload contract without exposing the customer name. */
    public Map<String, Object> toPayload() {
        return Map.of(
                "tokenNumber", token.tokenNumber(),
                "serviceId", token.serviceId(),
                "status", token.status().name(),
                "position", position);
    }
}
