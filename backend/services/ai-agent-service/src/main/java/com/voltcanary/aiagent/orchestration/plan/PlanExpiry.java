package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import java.time.Instant;

/** One read projection of a plan whose lifetime has ended. The stored state is never rewritten. */
public final class PlanExpiry {

    private PlanExpiry() {}

    /**
     * Unfinished work becomes EXPIRED and its question can no longer be answered. A successful plan
     * keeps its result. Steps, facts and receipts stay as stored.
     */
    public static IntentPlans.State project(IntentPlans.State state, Instant now) {
        if (state.status() == PlanStatus.SUCCEEDED || state.expiresAt().isAfter(now)) {
            return state;
        }
        return state.revise(
            state.revision(),
            PlanStatus.EXPIRED,
            state.steps(),
            state.goals(),
            state.facts(),
            null,
            state.focus(),
            state.skills(),
            state.reviews(),
            state.outputs()
        );
    }
}
