package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonCreator;

/** How the server settled one dashboard preparation. */
public enum RefinementOutcomeType {
    /** Every check passed and a new review holds the change. */
    APPLIED,
    /** Every requested property already held, so the earlier review stays. */
    ALREADY_SATISFIED,
    /** The user asked to keep the version; nothing else is proven. */
    KEPT,
    /** An exact saved version replaced the current one. */
    RESTORED,
    /** At least one check failed; the earlier review and the open goals stay. */
    REJECTED;

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RefinementOutcomeType fromWire(String value) {
        return valueOf(value);
    }

    /** The turn needs no review of its own. */
    public boolean keepsBase() {
        return this == ALREADY_SATISFIED || this == KEPT;
    }
}
