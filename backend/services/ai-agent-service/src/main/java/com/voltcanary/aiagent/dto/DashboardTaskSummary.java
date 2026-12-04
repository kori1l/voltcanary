package com.voltcanary.aiagent.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Owner-visible working values only; no model context, opaque refs or credentials. */
public record DashboardTaskSummary(
    UUID taskId,
    UUID branchId,
    long revision,
    Kind kind,
    String originalRequest,
    String name,
    UUID lastAcceptedReviewId,
    DashboardTaskState.Status status,
    String failureCategory,
    Instant expiresAt,
    List<DashboardTaskState.PendingChange> pending,
    SelectionStatus selectionStatus
) {
    public enum Kind {
        DASHBOARD;

        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static Kind fromWire(String value) {
            return valueOf(value);
        }
    }

    public enum SelectionStatus {
        UNVERIFIED,
        AVAILABLE,
        UNAVAILABLE;

        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static SelectionStatus fromWire(String value) {
            return valueOf(value);
        }
    }

    public static DashboardTaskSummary of(DashboardTaskState state) {
        return new DashboardTaskSummary(
            state.taskId(),
            state.branchId(),
            state.revision(),
            Kind.DASHBOARD,
            state.originalRequest(),
            state.name() == null ? null : state.name().value(),
            state.lastAcceptedReviewId(),
            state.status(),
            state.failureCategory(),
            state.expiresAt(),
            state.pending(),
            SelectionStatus.UNVERIFIED
        );
    }

    public DashboardTaskSummary withSelectionStatus(SelectionStatus selectionStatus) {
        return new DashboardTaskSummary(
            taskId,
            branchId,
            revision,
            kind,
            originalRequest,
            name,
            lastAcceptedReviewId,
            status,
            failureCategory,
            expiresAt,
            pending,
            selectionStatus
        );
    }
}
