package com.voltcanary.common.web;

/** Original lower-case observation tags; a failed attempt may still be retried. */
public enum OutboxPublishOutcome {
    PUBLISHED("published"),
    FAILED("failed");

    private final String tag;

    OutboxPublishOutcome(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
