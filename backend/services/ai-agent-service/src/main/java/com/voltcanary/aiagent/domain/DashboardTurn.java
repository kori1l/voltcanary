package com.voltcanary.aiagent.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record DashboardTurn(
    UUID turnId,
    UUID requestId,
    UUID taskId,
    UUID branchId,
    UUID userId,
    UUID accountId,
    String payloadHash,
    UUID baseReviewId,
    long revision,
    String message,
    Status status,
    String failureCategory,
    UUID reviewId,
    Instant leaseUntil,
    DashboardTaskState outcome
) {
    public DashboardTurn {
        Objects.requireNonNull(status, "Dashboard turn status is required");
    }

    public enum Status {
        PENDING,
        COMPLETED,
        FAILED;

        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static Status fromWire(String value) {
            return valueOf(value);
        }
    }
}
