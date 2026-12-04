package com.voltcanary.common.business.outbox;

/** Durable state of owner event delivery; publication metrics have a separate vocabulary. */
public enum EventOutboxStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    FAILED,
}
