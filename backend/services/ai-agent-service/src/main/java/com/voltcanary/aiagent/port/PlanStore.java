package com.voltcanary.aiagent.port;

import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Prepared;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Durable reviewed plans and the journal of their execution. Every read is limited to one owner. */
public interface PlanStore {
    record Stored(
        AgentPlan plan,
        UUID accountId,
        int version,
        String digest,
        Instant expiresAt,
        ReviewedPlanStatus status,
        ExecutePlanResponse execution,
        List<ResourceRef> refs
    ) {}

    record HistoryEntry(Stored review, Map<String, Object> context) {}

    Stored save(AgentPlan plan, Prepared context);

    /** A shorter owning review lease can never be renewed by the assistant's longer review TTL. */
    Stored saveBounded(AgentPlan plan, Prepared context, Instant ownerExpiresAt);

    Stored find(UUID id, Scope scope);

    /**
     * Reads a review and its planning context with one statement, to walk the review history.
     * The review has no references: load the chosen one with {@link #find} before it is used.
     */
    Optional<HistoryEntry> historyEntry(UUID id, Scope scope);

    Map<String, Object> context(UUID id, Scope scope);

    boolean claim(Stored saved, Scope scope, Integer version, String digest);

    void actionStarted(Stored saved, Scope scope, AgentAction action);

    /** A row leaves its recorded outcome before a retry, so an interruption stays uncertain. */
    void actionRetried(Stored saved, Scope scope, AgentAction action);

    boolean claimReconciliation(Stored saved, Scope scope);

    /** Private journal claim only. The executor must use native receipt/resource GETs, with no owner POST. */
    boolean claimNativeReceiptInspection(Stored saved, Scope scope);

    void actionFinished(Stored saved, Scope scope, ActionExecutionResponse result);

    void finish(Stored saved, Scope scope, ExecutePlanResponse result);

    List<ActionExecutionResponse> actionResults(AgentPlan plan);

    void recordConfirmation(Stored saved, Scope scope);

    /** Revoke execution eligibility without changing the immutable reviewed payload or completed receipts. */
    void invalidate(UUID id, Scope scope);

    static String actionKey(Scope scope, UUID plan, int version, UUID action) {
        return (
            "ai-" +
            scope.userId() +
            "-" +
            scope.accountId() +
            "-" +
            plan +
            "-" +
            version +
            "-" +
            action
        );
    }

    /**
     * Returns execution eligibility to a review that a replacement attempt retired. The payload, version,
     * digest and expiry stay as reviewed, and the user still confirms it.
     */
    boolean reinstate(Stored saved, Scope scope);
}
