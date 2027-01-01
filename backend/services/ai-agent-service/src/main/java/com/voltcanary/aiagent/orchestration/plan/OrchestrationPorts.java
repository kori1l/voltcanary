package com.voltcanary.aiagent.orchestration.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Command;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Manifest;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PlannerResponse;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Question;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RefinementOutcome;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.StepResponse;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.Scope;
import java.util.List;
import java.util.UUID;

public final class OrchestrationPorts {

    private OrchestrationPorts() {}

    /** Ephemeral checked-session authority. Never serialized into plan/model/turn state. */
    public record Session(AuthenticatedUser user, Scope owner, String authorization) {}

    public interface Models {
        default boolean automaticCorrections() {
            return true;
        }

        PlannerResponse plan(IntentPlans.ModelInput input, Session session, UUID callId);
        StepResponse step(IntentPlans.ModelInput input, Session session, UUID callId);

        default StepResponse repair(
            IntentPlans.ModelInput input,
            Session session,
            UUID callId,
            AssistantProtocol.Diagnostic diagnostic,
            Command rejected
        ) {
            throw IntentPlans.reject("REPAIR_UNAVAILABLE");
        }
    }

    @FunctionalInterface
    public interface Consultation {
        boolean run(
            IntentPlans.ModelInput input,
            String stepId,
            Session session,
            boolean nameRequested
        );
    }

    /** Counts an accepted turn before any model call; it may refuse the turn. */
    public interface Admissions {
        void accepted(AttemptLedger.Turn turn, String requestDigest);
    }

    /**
     * Prepares offered choices for storage: lasting resource identifiers instead of references
     * that end with the turn, and names that the user can tell apart.
     */
    @FunctionalInterface
    public interface QuestionChoices {
        Question present(
            Question question,
            IntentPlans.Token token,
            String stepId,
            Session session
        );
    }

    /** Verified result of a dashboard preparation. The summary is absent for an initial creation. */
    public record Refinement(RefinementOutcome outcome, String summary) {}

    public record Prepared(
        IntentPlans.Review review,
        List<IntentPlans.Output> outputs,
        Refinement refinement
    ) {
        public Prepared {
            outputs = List.copyOf(outputs);
        }

        public Prepared(IntentPlans.Review review, List<IntentPlans.Output> outputs) {
            this(review, outputs, null);
        }

        /** The kept version was executed earlier and has its own receipt. */
        boolean alreadyExecuted(ReviewedPlanStatus status) {
            return (
                refinement != null &&
                refinement.outcome().type().keepsBase() &&
                status == ReviewedPlanStatus.SUCCESS
            );
        }
    }

    @FunctionalInterface
    public interface CommandReviews {
        Prepared prepare(
            IntentPlans.ModelInput input,
            Manifest skill,
            Command command,
            Session session
        );
    }

    public interface Receipts {
        IntentPlans.Receipt inspect(IntentPlans.Review review, Session session);
        IntentPlans.Receipt execute(IntentPlans.Review review, Session session);
        IntentPlans.Receipt reconcile(IntentPlans.Review review, Session session);
        JsonNode output(IntentPlans.Output output, Session session);
        void invalidate(IntentPlans.Review review, Session session);

        /** Whether unfinished rows can be retried under the same approved review. */
        default boolean resumesRows(IntentPlans.Review review, Session session) {
            return false;
        }
    }
}
