package com.queueless.model;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable GET_TOKEN_INFO snapshot. Waiting positions are one-based and reflect
 * the queue when the lookup was performed. Tokens no longer waiting have
 * position zero, with their lifecycle status preserved.
 */
public record TokenInfoResult(Token token, int position) {
    public TokenInfoResult {
        Objects.requireNonNull(token, "token cannot be null");
        if ((token.status() == TokenStatus.WAITING && position < 1)
                || (token.status() != TokenStatus.WAITING && position != 0)) {
            throw new IllegalArgumentException("Waiting tokens require positive positions; other statuses require zero");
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
