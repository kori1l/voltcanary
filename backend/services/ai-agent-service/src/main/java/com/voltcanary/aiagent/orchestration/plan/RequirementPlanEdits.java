package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;

import com.voltcanary.aiagent.orchestration.collaboration.CollaborationStore;
import com.voltcanary.aiagent.orchestration.collaboration.NameConsultation;
import com.voltcanary.aiagent.orchestration.collaboration.Requirements;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingLiteral;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Focus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Input;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.StepState;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Applies requirement edits without I/O; review invalidation is committed with the returned plan. */
public final class RequirementPlanEdits {

    private static final int SINGLE_NAME_SLOT_COUNT = 1;
    private static final int MAX_DASHBOARD_NAME_CHARACTERS = 80;
    private static final int MAX_DEVICE_NAME_CHARACTERS = 255;

    private RequirementPlanEdits() {}

    public record Edit(IntentPlans.State state, List<UUID> invalidatedReviews) {
        public Edit {
            invalidatedReviews = List.copyOf(invalidatedReviews);
        }
    }

    public static Edit apply(
        IntentPlans.Token token,
        IntentPlans.State current,
        CollaborationStore.State before,
        CollaborationStore.State next,
        Set<String> stepIds,
        OrchestrationRequestKind kind
    ) {
        var requirements = next.requirements();
        var pending = PlanQuestions.fromRequirements(token, requirements);
        var previous = before.requirements().question();
        if (
            current.pendingQuestion() != null &&
            (previous == null ||
                !current.pendingQuestion().questionId().equals(previous.id().toString()))
        ) {
            throw conflict("ROOT_QUESTION_ALREADY_PENDING");
        }
        var invalidated = new ArrayList<UUID>();
        var reviews = new HashMap<>(current.reviews());
        var outputs = new HashMap<>(current.outputs());
        var focus = current.focus();
        for (String id : stepIds) {
            requireEditable(current.step(id));
            var review = reviews.remove(id);
            if (review != null) {
                invalidated.add(review.reviewId());
                focus = withoutReview(focus, review.reviewId());
            }
            outputs.remove(id);
        }
        var steps = current
            .steps()
            .stream()
            .map(step -> {
                if (
                    kind == OrchestrationRequestKind.REQUIREMENTS_ANSWER &&
                    current.pendingQuestion() != null &&
                    step.stepId().equals(current.pendingQuestion().stepId())
                ) {
                    return bindAnsweredName(step, previous, requirements);
                }
                return stepIds.contains(step.stepId())
                    ? IntentPlans.step(step, StepStatus.WAITING_INPUT, null, step.receiptId(), null)
                    : step;
            })
            .toList();
        var state = current.revise(
            current.revision(),
            pending == null ? PlanStatus.ACTIVE : PlanStatus.WAITING_INPUT,
            steps,
            current.goals(),
            current.facts(),
            pending,
            focus,
            current.skills(),
            reviews,
            outputs
        );
        return new Edit(state, invalidated);
    }

    private static void requireEditable(StepState step) {
        if (
            !Set.of(
                StepStatus.BLOCKED,
                StepStatus.READY,
                StepStatus.WAITING_DATA,
                StepStatus.WAITING_INPUT,
                StepStatus.WAITING_CONFIRMATION
            ).contains(step.status())
        ) {
            throw conflict("REQUIREMENT_STEP_NOT_EDITABLE");
        }
    }

    private static Focus withoutReview(Focus focus, UUID review) {
        if (focus == null || !Objects.equals(focus.reviewId(), review.toString())) {
            return focus;
        }
        return new Focus(
            focus.deviceRef(),
            focus.dashboardRef(),
            null,
            focus.stepId(),
            focus.origin()
        );
    }

    private static StepState bindAnsweredName(
        StepState step,
        Requirements.Question previous,
        Requirements.Snapshot requirements
    ) {
        if (
            previous == null ||
            previous.slots().size() != SINGLE_NAME_SLOT_COUNT ||
            !(step.status() == StepStatus.WAITING_INPUT) ||
            step.reviewId() != null ||
            step.receiptId() != null
        ) {
            throw conflict("REQUIREMENT_STEP_CHANGED");
        }
        var slot = requirements.slots().get(previous.slots().getFirst());
        String prefix = NameConsultation.pathPrefix(step.stepId());
        if (
            slot == null ||
            slot.status() != Requirements.Status.CONFIRMED ||
            !slot.path().startsWith(prefix) ||
            !slot.path().endsWith("/name") ||
            !"text-v1".equals(slot.schemaId())
        ) {
            throw conflict("REQUIREMENT_STEP_CHANGED");
        }
        var name = slot.value().path("value");
        int limit = "CREATE_DASHBOARD".equals(step.intentId())
            ? MAX_DASHBOARD_NAME_CHARACTERS
            : MAX_DEVICE_NAME_CHARACTERS;
        if (!name.isTextual() || name.textValue().isBlank() || name.textValue().length() > limit) {
            throw Requirements.invalid("REQUIREMENT_NAME_INVALID");
        }
        var inputs = new ArrayList<>(
            step
                .inputs()
                .stream()
                .filter(input -> !"name".equals(input.field()))
                .toList()
        );
        inputs.add(new Input("name", new BindingLiteral(BindingKind.LITERAL, name)));
        return new StepState(
            step.stepId(),
            step.intentId(),
            step.skillVersion(),
            step.schemaVersion(),
            step.revision() + 1,
            step.dependsOn(),
            List.copyOf(inputs),
            step.goalIds(),
            StepStatus.READY,
            null,
            null,
            null,
            List.of(),
            step.refinementOutcome()
        );
    }
}
