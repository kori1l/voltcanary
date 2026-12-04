package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Limits;
import java.time.Duration;

/** Existing primary-assistant reservation budgets and conservative model size allowances. */
final class PrimaryModelBudgetPolicy {

    static final long MAX_OUTPUT_TOKENS = 12_000L;
    static final long MODEL_CONTEXT_TOKENS = 128_000L;
    static final long MODEL_INPUT_TOKENS = 112_000L;
    static final long PROVIDER_FRAMING_TOKENS = 4096L;
    static final long UNKNOWN_COST_UPPER_BOUND_MICROS = 100_000L;
    private static final String CURRENCY = "USD";
    private static final long TURN_MAX_CALLS = 6L;
    private static final long TURN_MAX_INPUT_TOKENS = 700_000L;
    private static final long TURN_MAX_OUTPUT_TOKENS = 72_000L;
    private static final Duration TURN_MAX_ELAPSED = Duration.ofMinutes(4);
    private static final long TURN_MAX_COST_MICROS = 600_000L;
    private static final long PLAN_MAX_CALLS = 60L;
    private static final long PLAN_MAX_INPUT_TOKENS = 7_000_000L;
    private static final long PLAN_MAX_OUTPUT_TOKENS = 720_000L;
    private static final Duration PLAN_MAX_ELAPSED = Duration.ofHours(1);
    private static final long PLAN_MAX_COST_MICROS = 6_000_000L;

    static Limits turnLimits() {
        return new Limits(
            TURN_MAX_CALLS,
            TURN_MAX_INPUT_TOKENS,
            TURN_MAX_OUTPUT_TOKENS,
            TURN_MAX_ELAPSED.toMillis(),
            TURN_MAX_COST_MICROS,
            CURRENCY
        );
    }

    static Limits planLimits() {
        return new Limits(
            PLAN_MAX_CALLS,
            PLAN_MAX_INPUT_TOKENS,
            PLAN_MAX_OUTPUT_TOKENS,
            PLAN_MAX_ELAPSED.toMillis(),
            PLAN_MAX_COST_MICROS,
            CURRENCY
        );
    }

    private PrimaryModelBudgetPolicy() {}
}
