package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.stable;

import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.Consultations;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.collaboration.QuestionArbiter;
import com.voltcanary.aiagent.orchestration.collaboration.RequirementChanges;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PendingQuestion;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Question;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Pure question selection and requirement projection; the store owns atomic persistence. */
public final class PlanQuestions {

    private static final Duration QUESTION_TTL = Duration.ofMinutes(10);
    private static final int UNAMBIGUOUS_STEP_COUNT = 1;
    private static final int SINGLE_NAME_SLOT_COUNT = 1;
    private static final long INITIAL_SLOT_REVISION = 0L;
    private static final long INITIAL_QUESTION_REVISION = 0L;

    private final ProtocolValidator validator;

    public PlanQuestions(ProtocolValidator validator) {
        this.validator = validator;
    }

    public record ConsultationQuestion(
        IntentPlans.State plan,
        Requirements.Snapshot requirements,
        Requirements.Question question
    ) {}

    public static boolean canArbitrate(IntentPlans.State state) {
        return (
            state.pendingQuestion() == null &&
            state.status() == PlanStatus.ACTIVE &&
            state
                .steps()
                .stream()
                .anyMatch(step -> step.status() == StepStatus.PREPARING)
        );
    }

    public ConsultationQuestion arbitrate(
        IntentPlans.Token token,
        IntentPlans.State state,
        CollaborationStore.State snapshot,
        Instant now
    ) {
        var waiting = snapshot
            .consultations()
            .tasks()
            .values()
            .stream()
            .filter(
                task ->
                    task.status() == Consultations.Status.WAITING_USER &&
                    task.assignment() != null &&
                    token.requestId().equals(task.assignment().originatingTurnId()) &&
                    task.request().inputRefs().isEmpty()
            )
            .sorted(Comparator.comparing(Consultations.Task::id))
            .toList();
        if (waiting.isEmpty() || snapshot.requirements().question() != null) {
            return null;
        }
        var eligibleSteps = state
            .steps()
            .stream()
            .filter(
                step ->
                    "CREATE_DASHBOARD".equals(step.intentId()) &&
                    step.status() == StepStatus.PREPARING &&
                    step.reviewId() == null &&
                    step.receiptId() == null
            )
            .toList();
        if (eligibleSteps.size() != UNAMBIGUOUS_STEP_COUNT) {
            return null;
        }
        var step = eligibleSteps.getFirst();
        String prefix = NameConsultation.pathPrefix(step.stepId());
        var changes = new RequirementChanges((type, value) ->
            validator.validate("collab.VclLiteral", value)
        );
        var arbiter = new QuestionArbiter(changes);
        UUID questionId = stable(token.requestId(), "consultation-question");
        Instant expiry = now.plus(QUESTION_TTL).isBefore(state.expiresAt())
            ? now.plus(QUESTION_TTL)
            : state.expiresAt();
        var decision = arbiter.decide(
            snapshot.requirements(),
            waiting,
            Set.of(),
            questionId,
            token.requestId(),
            now,
            expiry
        );
        var question = decision.requirements().question();
        if (question == null || question.slots().size() != SINGLE_NAME_SLOT_COUNT) {
            return null;
        }
        var slot = decision.requirements().slots().get(question.slots().getFirst());
        if (
            !slot.path().startsWith(prefix) ||
            !slot.path().endsWith("/name") ||
            !"text-v1".equals(slot.schemaId())
        ) {
            return null;
        }
        var pending = new PendingQuestion(
            questionId.toString(),
            stable(token.requestId(), "REPLY").toString(),
            step.stepId(),
            token.revision() + 1,
            new Question(question.text(), List.of("name"), List.of())
        );
        var plan = IntentPlans.replace(
            state,
            IntentPlans.step(step, StepStatus.WAITING_INPUT, null, null, null),
            PlanStatus.WAITING_INPUT,
            pending
        );
        return new ConsultationQuestion(plan, decision.requirements(), question);
    }

    public static boolean supportsNameQuestion(IntentPlans.State state) {
        var pending = state.pendingQuestion();
        return (
            pending != null &&
            pending.stepId() != null &&
            pending.question().missingFields().equals(List.of("name")) &&
            (pending.question().choices() == null || pending.question().choices().isEmpty()) &&
            state
                .steps()
                .stream()
                .anyMatch(
                    step ->
                        pending.stepId().equals(step.stepId()) &&
                        Set.of("CREATE_DASHBOARD", "CREATE_DEVICE").contains(step.intentId())
                )
        );
    }

    public static boolean shouldSynchronize(
        IntentPlans.Token token,
        IntentPlans.State state,
        IntentPlans.State current
    ) {
        var pending = state.pendingQuestion();
        if (pending != null && Objects.equals(token.answeredQuestion(), pending)) {
            return false;
        }
        return (
            supportsNameQuestion(state) ||
            current.pendingQuestion() != null ||
            token.answeredQuestion() != null
        );
    }

    public CollaborationStore.State synchronize(
        IntentPlans.Token token,
        IntentPlans.State state,
        CollaborationStore.State before,
        Instant now
    ) {
        var pending = state.pendingQuestion();
        boolean supported = supportsNameQuestion(state);
        var requirements = before.requirements();
        if (supported) {
            UUID questionId = UUID.fromString(pending.questionId());
            String path = NameConsultation.pathPrefix(pending.stepId()) + questionId + "/name";
            var slot = new Requirements.Slot(
                questionId,
                path,
                "text-v1",
                true,
                Requirements.Status.UNKNOWN,
                null,
                Set.of(token.messageId()),
                Set.of(),
                Set.of(),
                INITIAL_SLOT_REVISION,
                Requirements.Origin.MODEL_PROPOSED
            );
            var changes = new RequirementChanges((schema, value) ->
                validator.validate("collab.VclLiteral", value)
            );
            requirements = changes.propose(
                requirements,
                requirements.revision(),
                token.requestId(),
                List.of(slot),
                Set.of(token.messageId())
            );
            var expires = now.plus(QUESTION_TTL);
            if (state.expiresAt().isBefore(expires)) {
                expires = state.expiresAt();
            }
            requirements = changes.question(
                requirements,
                new Requirements.Question(
                    questionId,
                    INITIAL_QUESTION_REVISION,
                    requirements.revision(),
                    List.of(slot.id()),
                    pending.question().text(),
                    List.of(),
                    Set.of(),
                    expires
                ),
                now
            );
        } else if (requirements.question() != null) {
            requirements = new Requirements.Snapshot(
                requirements.version(),
                requirements.planId(),
                requirements.revision(),
                requirements.slots(),
                null,
                requirements.events()
            );
        }
        return new CollaborationStore.State(
            before.revision() + 1,
            requirements,
            before.consultations()
        );
    }

    public static PendingQuestion fromRequirements(
        IntentPlans.Token token,
        Requirements.Snapshot requirements
    ) {
        var question = requirements.question();
        if (question == null) {
            return null;
        }
        // Typed choices belong to the collaboration contract, not legacy assistant input bindings.
        var fields = question.slots().stream().map(UUID::toString).toList();
        return new PendingQuestion(
            question.id().toString(),
            stable(token.requestId(), "REPLY").toString(),
            null,
            token.revision() + 1,
            new Question(question.text(), fields, List.of())
        );
    }
}
