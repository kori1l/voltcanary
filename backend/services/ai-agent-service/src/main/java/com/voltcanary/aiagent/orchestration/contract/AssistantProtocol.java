package com.voltcanary.aiagent.orchestration.contract;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.GoalDisposition;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Typed wire shapes of the canonical assistant-v2 schema. Use ProtocolValidator before binding. */
public final class AssistantProtocol {

    public static final String VERSION = "assistant-v2";
    public static final String PROPOSAL_TOOL_NAME = "assistant_proposal";
    public static final int MAX_PLAN_STEPS = 8;
    public static final int MAX_PLAN_GOALS = 32;

    private AssistantProtocol() {}

    public record Fact(
        String factId,
        String field,
        JsonNode value,
        ParameterOrigin origin,
        String sourceMessageId,
        String receiptId,
        FactConfirmation confirmation
    ) {
        public Fact {
            Objects.requireNonNull(origin, "Fact origin is required");
            Objects.requireNonNull(confirmation, "Fact confirmation is required");
        }
    }

    public record Choice(String ref, String kind, String label, JsonNode properties) {}

    public record Goal(
        String goalId,
        String sourceMessageId,
        String text,
        GoalDisposition disposition,
        String supersededByMessageId
    ) {}

    public record BindingLiteral(BindingKind kind, JsonNode value) implements Binding {
        public BindingLiteral {
            Objects.requireNonNull(kind).require(BindingKind.LITERAL);
        }
    }

    public record BindingFactRef(BindingKind kind, String factId) implements Binding {
        public BindingFactRef {
            Objects.requireNonNull(kind).require(BindingKind.FACT_REF);
        }
    }

    public record BindingStepOutput(
        BindingKind kind,
        String stepId,
        String outputKey
    ) implements Binding {
        public BindingStepOutput {
            Objects.requireNonNull(kind).require(BindingKind.STEP_OUTPUT);
        }
    }

    public record Input(String field, Binding binding) {}

    public record StepProposal(
        String stepId,
        String intentId,
        List<String> dependsOn,
        List<Input> inputs,
        List<String> goalIds
    ) {}

    public record QuestionChoicesItem(String label, List<Input> bindings) {}

    public record Question(
        String text,
        List<String> missingFields,
        List<QuestionChoicesItem> choices
    ) {}

    public record Diagnostic(
        String category,
        String code,
        String message,
        List<String> fieldPaths,
        Boolean retriable
    ) {}

    public record LoaderRequest(
        String loaderId,
        String argumentsSchemaId,
        JsonNode arguments,
        String cursor
    ) {}

    public record ContextSize(Long utf8Bytes, Long inputTokens, RequestSizePrecision estimate) {}

    public record Context(
        String version,
        String kind,
        String snapshotId,
        String asOf,
        String projectionVersion,
        ContextCompleteness completeness,
        List<String> omittedSections,
        List<Fact> facts,
        List<Choice> choices,
        List<Goal> goals,
        String baseReviewId,
        String baseDigest,
        List<LoaderRequest> contextRequests,
        ContextSize size,
        Dialogue dialogue
    ) {}

    public record IntentSummaryOutputsItem(String key, String type) {}

    public record IntentSummary(
        String intentId,
        String description,
        List<String> inputKeys,
        List<IntentSummaryOutputsItem> outputs,
        List<String> requires
    ) {}

    public record PlanSummaryStepsItem(
        String stepId,
        String intentId,
        StepStatus status,
        String receiptId,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<String> dependsOn,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<String> goalIds
    ) {
        public PlanSummaryStepsItem(
            String stepId,
            String intentId,
            StepStatus status,
            String receiptId
        ) {
            this(stepId, intentId, status, receiptId, null, null);
        }
    }

    public record PlanSummary(
        String planId,
        Long revision,
        List<PlanSummaryStepsItem> steps,
        List<Goal> goals
    ) {}

    public record RoutingPreference(ModelRoutingMode mode, String policyId, String modelConfigId) {}

    public record TurnSubmitSelectionItem(String field, String ref) {}

    public record TurnSubmit(
        String version,
        String kind,
        String requestId,
        Long expectedRevision,
        String message,
        String selectedReviewId,
        List<TurnSubmitSelectionItem> selection,
        RoutingPreference routing,
        String replyToQuestionId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String continueStepId
    ) {
        public TurnSubmit(
            String version,
            String kind,
            String requestId,
            Long expectedRevision,
            String message,
            String selectedReviewId,
            List<TurnSubmitSelectionItem> selection,
            RoutingPreference routing,
            String replyToQuestionId
        ) {
            this(
                version,
                kind,
                requestId,
                expectedRevision,
                message,
                selectedReviewId,
                selection,
                routing,
                replyToQuestionId,
                null
            );
        }
    }

    public record PlannerRequest(
        String version,
        String kind,
        String requestId,
        String messageId,
        String message,
        List<IntentSummary> catalogue,
        PlanSummary planSummary,
        List<Fact> facts,
        List<Choice> resourceChoices,
        Dialogue dialogue
    ) {}

    public record PlannerResponse(
        String version,
        String kind,
        PlannerDecision decision,
        String explanation,
        String targetStepId,
        List<String> supersedesStepIds,
        Question question,
        List<StepProposal> steps,
        List<GoalProposal> proposedGoals,
        List<String> supersedesGoalIds
    ) {}

    public record ManifestParameterRulesItem(
        String field,
        String type,
        Boolean required,
        Boolean nullable,
        String description,
        Long maxLength,
        List<JsonNode> allowedValues,
        ParameterProposalPolicy proposalPolicy
    ) {
        public ManifestParameterRulesItem {
            Objects.requireNonNull(proposalPolicy, "Proposal policy is required");
        }
    }

    public record ManifestOutputsItem(String key, String type) {}

    public record ManifestInstructions(String text, String digest) {}

    public record Manifest(
        String version,
        String kind,
        String skillId,
        String skillVersion,
        String intentId,
        String description,
        List<String> protocolVersions,
        String inputSchemaId,
        String outputSchemaId,
        String commandSchemaId,
        List<ManifestParameterRulesItem> parameterRules,
        List<ManifestOutputsItem> outputs,
        SkillExecutionMode executionMode,
        SkillConfirmation confirmation,
        List<String> loaderIds,
        List<String> toolIds,
        List<String> checkIds,
        String modelProfileId,
        Long maxContextBytes,
        ManifestInstructions instructions
    ) {}

    public record Command(String schemaId, String schemaVersion, JsonNode payload) {}

    public record StepRequestSkill(String skillId, String skillVersion) {}

    public record StepRequestInstructions(String text, String digest) {}

    public record StepRequest(
        String version,
        String kind,
        String callId,
        String planId,
        String stepId,
        String intentId,
        StepRequestSkill skill,
        StepRequestInstructions instructions,
        Context context,
        String responseSchemaId,
        Diagnostic repair,
        String messageId,
        String message,
        @JsonInclude(JsonInclude.Include.NON_NULL) JsonNode contract,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<LoadedContext> loadResults
    ) {
        public StepRequest(
            String version,
            String kind,
            String callId,
            String planId,
            String stepId,
            String intentId,
            StepRequestSkill skill,
            StepRequestInstructions instructions,
            Context context,
            String responseSchemaId,
            Diagnostic repair,
            String messageId,
            String message
        ) {
            this(
                version,
                kind,
                callId,
                planId,
                stepId,
                intentId,
                skill,
                instructions,
                context,
                responseSchemaId,
                repair,
                messageId,
                message,
                null,
                null
            );
        }
    }

    public record LoadedContext(
        String loaderId,
        String snapshotId,
        String asOf,
        ContextCompleteness completeness,
        String nextCursor,
        JsonNode data
    ) {}

    public record StepResponsePrepared(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation,
        Command command
    ) implements StepResponse {}

    public record StepResponseQuestion(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation,
        Question question
    ) implements StepResponse {}

    public record StepResponseNeedContext(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation,
        List<LoaderRequest> requests
    ) implements StepResponse {}

    public record StepResponseNoChange(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation,
        List<String> goalIds
    ) implements StepResponse {}

    public record StepResponseUnsupported(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation,
        Diagnostic diagnostic
    ) implements StepResponse {}

    public record StepResponseReplanRequired(
        String version,
        String kind,
        StepOutcome outcome,
        String explanation
    ) implements StepResponse {}

    public record ExistingDevice(UUID deviceId, String name) {}

    /** Every widget of a full dashboard in each change category. */
    public static final int MAX_REFINEMENT_CHANGES = 128;

    /** One verified difference. Before and after are present where a short text describes it. */
    public record RefinementChange(
        RefinementChangeKind kind,
        @JsonInclude(JsonInclude.Include.NON_NULL) String widgetId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String title,
        @JsonInclude(JsonInclude.Include.NON_NULL) String before,
        @JsonInclude(JsonInclude.Include.NON_NULL) String after
    ) {}

    /** Server-owned result of the latest dashboard preparation; it never rewrites a saved review. */
    public record RefinementOutcome(
        RefinementOutcomeType type,
        String requestId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String baseReviewId,
        List<RefinementChange> changes,
        List<String> settledGoalIds,
        List<String> openGoalIds,
        List<String> failedChecks
    ) {
        public RefinementOutcome {
            changes = List.copyOf(changes);
            settledGoalIds = List.copyOf(settledGoalIds);
            openGoalIds = List.copyOf(openGoalIds);
            failedChecks = List.copyOf(failedChecks);
        }
    }

    public record StepState(
        String stepId,
        String intentId,
        String skillVersion,
        String schemaVersion,
        Long revision,
        List<String> dependsOn,
        List<Input> inputs,
        List<String> goalIds,
        StepStatus status,
        String reviewId,
        String receiptId,
        Diagnostic diagnostic,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ExistingDevice> existingDevices,
        @JsonInclude(JsonInclude.Include.NON_NULL) RefinementOutcome refinementOutcome
    ) {
        public StepState {
            existingDevices = existingDevices == null ? List.of() : List.copyOf(existingDevices);
        }

        public StepState(
            String stepId,
            String intentId,
            String skillVersion,
            String schemaVersion,
            Long revision,
            List<String> dependsOn,
            List<Input> inputs,
            List<String> goalIds,
            StepStatus status,
            String reviewId,
            String receiptId,
            Diagnostic diagnostic,
            List<ExistingDevice> existingDevices
        ) {
            this(
                stepId,
                intentId,
                skillVersion,
                schemaVersion,
                revision,
                dependsOn,
                inputs,
                goalIds,
                status,
                reviewId,
                receiptId,
                diagnostic,
                existingDevices,
                null
            );
        }

        public StepState(
            String stepId,
            String intentId,
            String skillVersion,
            String schemaVersion,
            Long revision,
            List<String> dependsOn,
            List<Input> inputs,
            List<String> goalIds,
            StepStatus status,
            String reviewId,
            String receiptId,
            Diagnostic diagnostic
        ) {
            this(
                stepId,
                intentId,
                skillVersion,
                schemaVersion,
                revision,
                dependsOn,
                inputs,
                goalIds,
                status,
                reviewId,
                receiptId,
                diagnostic,
                List.of()
            );
        }
    }

    public record PlanState(
        String version,
        String kind,
        String planId,
        String conversationId,
        Long revision,
        PlanStatus status,
        List<StepState> steps,
        List<Fact> facts,
        List<Goal> goals,
        String policyId,
        String policyVersion,
        String budgetId,
        String expiresAt,
        PendingQuestion pendingQuestion,
        Focus focus
    ) {}

    public record Limits(
        Long maxCalls,
        Long maxInputTokens,
        Long maxOutputTokens,
        Long maxElapsedMs,
        Long maxCostMicros,
        String currency
    ) {}

    public record Candidate(
        String providerId,
        String modelConfigId,
        String qualificationId,
        Long contextWindow,
        Long maxInputTokens,
        Long maxOutputTokens,
        ModelOutputMode outputMode,
        String priceSnapshotId
    ) {}

    public record RoutingPolicyProfilesItem(
        String profileId,
        List<String> intentIds,
        List<ModelCallPhase> phases,
        List<Candidate> candidates,
        Boolean allowEscalation
    ) {}

    public record RoutingPolicy(
        String version,
        String kind,
        String policyId,
        String policyVersion,
        ModelRoutingMode mode,
        String pinnedModelConfigId,
        List<RoutingPolicyProfilesItem> profiles,
        Limits turnLimits,
        Limits planLimits,
        UnknownPriceBehavior unknownPriceBehavior,
        Long unknownCostUpperBoundMicros,
        BigDecimal successCostRatioAtMost,
        String referenceProfileId
    ) {}

    public record Usage(
        Long inputTokens,
        Long cachedInputTokens,
        Long outputTokens,
        Long reasoningTokens,
        Long costMicros
    ) {}

    public record BudgetStateAttemptsItem(
        String callId,
        ModelCallPhase phase,
        String stepId,
        String providerId,
        String modelConfigId,
        String routeReason,
        String priceSnapshotId,
        Long estimatedInputTokens,
        Long reservedOutputTokens,
        Long reservedCostMicros,
        ModelAttemptStatus status,
        Usage usage
    ) {}

    public record BudgetState(
        String version,
        String kind,
        String budgetId,
        String planId,
        String turnId,
        Long revision,
        Limits limits,
        Long callsStarted,
        Long reservedCostMicros,
        Long actualCostMicros,
        BudgetStatus status,
        List<BudgetStateAttemptsItem> attempts
    ) {}

    public record ConfirmationRequest(
        String version,
        String kind,
        String requestId,
        String stepId,
        String reviewId,
        Long expectedRevision,
        Long expectedVersion,
        String payloadDigest
    ) {}

    public record ControlRequest(
        String version,
        String kind,
        String requestId,
        Long expectedRevision,
        ControlAction action,
        String stepId
    ) {}

    public record TurnResponseConfirmation(String reviewId, Long version, String payloadDigest) {}

    public record TurnResponse(
        String version,
        String kind,
        String requestId,
        String conversationId,
        Long revision,
        String planId,
        String stepId,
        String outcome,
        String message,
        String reviewId,
        Question question,
        Diagnostic diagnostic,
        TurnResponseConfirmation confirmation,
        String traceTurnId,
        String questionId
    ) {}

    public record GoalProposal(String goalId, String sourceMessageId, String text) {}

    public record PriceSnapshotRates(
        BigDecimal inputMicrosPerMillion,
        BigDecimal cachedInputMicrosPerMillion,
        BigDecimal outputMicrosPerMillion,
        BigDecimal additionalMicrosPerCall
    ) {}

    public record PriceSnapshot(
        String version,
        String kind,
        String priceSnapshotId,
        String providerId,
        String modelConfigId,
        String currency,
        String effectiveAt,
        String expiresAt,
        String source,
        String sourceRef,
        PriceSnapshotRates rates,
        Boolean reasoningIncludedInOutput
    ) {}

    public record PendingQuestion(
        String questionId,
        String assistantMessageId,
        String stepId,
        Long askedAtRevision,
        Question question
    ) {}

    public record Focus(
        String deviceRef,
        String dashboardRef,
        String reviewId,
        String stepId,
        FocusOrigin origin
    ) {}

    public record DialogueMessagesItem(
        String messageId,
        Long sequence,
        DialogueMessageRole role,
        DialogueMessageKind kind,
        String text,
        String stepId,
        String reviewId,
        String questionId
    ) {}

    public record DialogueResourceEventsItem(
        String eventId,
        Long sequence,
        String sourceMessageId,
        String intentId,
        String stepId,
        List<String> resourceRefs,
        String receiptId,
        String status,
        String summary
    ) {}

    public record Dialogue(
        List<DialogueMessagesItem> messages,
        PendingQuestion pendingQuestion,
        Focus focus,
        List<DialogueResourceEventsItem> resourceEvents,
        ContextCompleteness historyCompleteness,
        Long omittedMessageCount,
        String historyCursor
    ) {}

    @JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "kind",
        visible = true
    )
    @JsonSubTypes({
        @JsonSubTypes.Type(value = BindingLiteral.class, name = "literal"),
        @JsonSubTypes.Type(value = BindingFactRef.class, name = "fact_ref"),
        @JsonSubTypes.Type(value = BindingStepOutput.class, name = "step_output"),
    })
    public sealed interface Binding permits BindingLiteral, BindingFactRef, BindingStepOutput {
        BindingKind kind();
    }

    @JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "outcome",
        visible = true
    )
    @JsonSubTypes({
        @JsonSubTypes.Type(value = StepResponsePrepared.class, name = "PREPARED"),
        @JsonSubTypes.Type(value = StepResponseQuestion.class, name = "QUESTION"),
        @JsonSubTypes.Type(value = StepResponseNeedContext.class, name = "NEED_CONTEXT"),
        @JsonSubTypes.Type(value = StepResponseNoChange.class, name = "NO_CHANGE"),
        @JsonSubTypes.Type(value = StepResponseUnsupported.class, name = "UNSUPPORTED"),
        @JsonSubTypes.Type(value = StepResponseReplanRequired.class, name = "REPLAN_REQUIRED"),
    })
    public sealed interface StepResponse
        permits
            StepResponsePrepared,
            StepResponseQuestion,
            StepResponseNeedContext,
            StepResponseNoChange,
            StepResponseUnsupported,
            StepResponseReplanRequired {}

    public record AssessmentCheck(
        String sourceMessageId,
        String sourceQuote,
        String criterion,
        AssessmentVerdict verdict,
        List<String> widgetKeys,
        String evidence
    ) {}

    public record AssessmentResponse(
        String version,
        String kind,
        String candidateDigest,
        AssessmentVerdict verdict,
        List<AssessmentCheck> checks
    ) {}
}
