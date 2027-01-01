package com.voltcanary.common.web;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** All monetary amounts are integer USD millionths. Windows are half open UTC intervals. */
public final class Commercial {

    private Commercial() {}

    public static final String ROOT = "/internal/commercial";
    public static final String DEMO = "X-Temporary-Simulation";
    public static final String BATCH = "X-Device-Reservation";

    public enum Plan {
        TRIAL,
        CONTRACT,
    }

    public enum State {
        ACTIVE,
        SUSPENDED,
    }

    public enum Meter {
        DEVICE,
        TURN,
        PROVIDER,
        TOKENS,
        COST_MICROS,
        CONCURRENCY,
        SIMULATOR,
        SIMULATOR_SECONDS,
        INGRESS,
        NOTIFICATION,
        OUTBOUND,
        RETENTION_DAYS,
    }

    public enum Reason {
        AVAILABLE,
        UNASSIGNED,
        SUSPENDED,
        EXPIRED,
        EXHAUSTED,
        GLOBAL_LIMIT,
        STOPPED,
        UNAVAILABLE,
        CONFLICT,
    }

    public enum Recovery {
        CONTINUE,
        WAIT_OR_UPGRADE,
        CONTACT_OPERATOR,
        RETRY_LATER,
        RELOAD,
    }

    public enum Phase {
        RESERVED,
        COMMITTED,
        RELEASED,
        UNCERTAIN,
    }

    public enum Outcome {
        SUCCESS,
        FAILED,
        CANCELLED,
        UNKNOWN,
    }

    public record Retention(UUID account, UUID device, Instant before) {}

    /** A demonstration device has only simulated data and is removed after its expiry. */
    public record DemoState(boolean temporary, Instant expiresAt) {
        public static final DemoState PERMANENT = new DemoState(false, null);
    }

    public record AccountRef(UUID id) {}

    public record Payer(UUID id, String paymentReference) {}

    public record Period(Instant start, Instant end) {}

    public record PlanRevision(
        UUID id,
        Plan kind,
        long priceMicros,
        int periodDays,
        Map<Meter, Long> ceilings
    ) {}

    public record Agreement(
        UUID id,
        Payer payer,
        PlanRevision plan,
        Instant startsAt,
        Instant endsAt,
        State state,
        Set<AccountRef> accounts
    ) {}

    public record Decision(
        Reason reason,
        Recovery recovery,
        Meter meter,
        long remaining,
        Instant resetAt
    ) {
        public boolean allowed() {
            return reason == Reason.AVAILABLE;
        }
    }

    public record Allowance(
        Plan plan,
        Period period,
        Decision decision,
        Map<Meter, Long> remaining
    ) {}

    public record Request(
        UUID account,
        UUID operation,
        Meter meter,
        long units,
        long tokens,
        long micros,
        String digest
    ) {
        public static Request one(UUID account, UUID operation, Meter meter) {
            return new Request(account, operation, meter, 1, 0, 0, operation.toString());
        }
    }

    public record Settlement(
        UUID account,
        UUID operation,
        Outcome outcome,
        Long inputTokens,
        Long outputTokens,
        Long micros
    ) {}

    public record Permit(
        Decision decision,
        Phase phase,
        Instant deadline,
        boolean replay,
        Instant oldestReading
    ) {
        public static Permit denied(Decision decision) {
            return new Permit(decision, null, null, false);
        }

        public Permit(Decision decision, Phase phase, Instant deadline, boolean replay) {
            this(decision, phase, deadline, replay, null);
        }
    }
}
