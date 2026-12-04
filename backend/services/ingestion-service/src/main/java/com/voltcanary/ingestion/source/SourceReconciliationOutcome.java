package com.voltcanary.ingestion.source;

public enum SourceReconciliationOutcome {
    REFRESHED("refreshed"),
    EVICTED("evicted"),
    FAILED("failed");

    private final String tag;

    SourceReconciliationOutcome(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }
}
