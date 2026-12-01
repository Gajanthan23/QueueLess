package com.queueless.model;

/** Token lifecycle values shared by the queue engine and protocol payloads. */
public enum TokenStatus {
    WAITING,
    CALLED,
    SERVED,
    SKIPPED
}
