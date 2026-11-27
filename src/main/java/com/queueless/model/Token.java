package com.queueless.model;

import java.util.Objects;

/**
 * Immutable token snapshot. Queue positions are calculated by the queue manager,
 * rather than stored on a token where they could become stale.
 */
public record Token(String tokenNumber, String customerName, String serviceId, TokenStatus status) {
    public Token {
        tokenNumber = requireNonBlank(tokenNumber, "tokenNumber");
        customerName = requireNonBlank(customerName, "customerName");
        serviceId = requireNonBlank(serviceId, "serviceId");
        Objects.requireNonNull(status, "status cannot be null");
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be null or blank");
        }
        return value.trim();
    }
}
