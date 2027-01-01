package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Step response transitions with explicit state, authorization and consultation inputs. */
final class IntentStepTransitions {

    record Decision(IntentPlans.State state, IntentTurnNode route, String reply, boolean replan) {}

    static Decision accept(
        IntentPlans.State state,
        String stepId,
        AssistantProtocol.StepResponse response,
        boolean allowReplan,
        boolean repaired,
        Set<String> loaderIds,
        BooleanSupplier consultation,
        Function<AssistantProtocol.Question, AssistantProtocol.PendingQuestion> questions
    ) {
        String reply = null;
        var old = state.step(stepId);
        if (response instanceof AssistantProtocol.StepResponseReplanRequired) {
            if (!allowReplan || repaired) {
                throw reject("REPLAN_LIMIT_REACHED");
            }
            state = moved(
                state,
                old,
                StepStatus.WAITING_INPUT,
                null,
                PlanStatus.ACTIVE,
                state.pendingQuestion()
            );
            return new Decision(state, IntentTurnNode.PLAN, null, true);
        } else if (response instanceof AssistantProtocol.StepResponseQuestion asked) {
            if (
                "CREATE_DASHBOARD".equals(old.intentId()) &&
                old.reviewId() == null &&
                asked.question().missingFields().equals(List.of("name")) &&
                asked.question().choices().isEmpty() &&
                consultation.getAsBoolean()
            ) {
                return new Decision(state, IntentTurnNode.FINISH, asked.question().text(), false);
            }
            var pending = questions.apply(asked.question());
            state = moved(
                state,
                old,
                StepStatus.WAITING_INPUT,
                null,
                PlanStatus.WAITING_INPUT,
                pending
            );
            reply = asked.question().text();
        } else if (response instanceof AssistantProtocol.StepResponsePrepared prepared) {
            return new Decision(state, IntentTurnNode.COMPILE, null, false);
        } else if (response instanceof AssistantProtocol.StepResponseNeedContext context) {
            if (
                context
                    .requests()
                    .stream()
                    .anyMatch(request -> !loaderIds.contains(request.loaderId()))
            ) {
                throw reject("LOADER_UNAVAILABLE");
            }
            state = moved(
                state,
                old,
                StepStatus.WAITING_DATA,
                null,
                PlanStatus.WAITING_DATA,
                null
            ).contextRequests(context.requests());
            reply = context.explanation();
        } else if (response instanceof AssistantProtocol.StepResponseNoChange noChange) {
            var diagnostic = new AssistantProtocol.Diagnostic(
                "OUTCOME",
                "POSTCONDITIONS_REQUIRED",
                AssistantMessages.WAITING_FOR_SERVER_OUTCOME_VERIFICATION.text(),
                List.of(),
                false
            );
            state = moved(
                state,
                old,
                StepStatus.WAITING_DATA,
                diagnostic,
                PlanStatus.WAITING_DATA,
                null
            );
            reply = noChange.explanation();
        } else if (response instanceof AssistantProtocol.StepResponseUnsupported unsupported) {
            state = moved(
                state,
                old,
                StepStatus.FAILED,
                unsupported.diagnostic(),
                PlanStatus.FAILED,
                null
            );
            reply = unsupported.explanation();
        }
        return new Decision(state, IntentTurnNode.FINISH, reply, false);
    }

    private static IntentPlans.State moved(
        IntentPlans.State state,
        AssistantProtocol.StepState step,
        StepStatus status,
        AssistantProtocol.Diagnostic diagnostic,
        PlanStatus plan,
        AssistantProtocol.PendingQuestion pending
    ) {
        return IntentPlans.replace(
            state,
            IntentPlans.step(step, status, step.reviewId(), step.receiptId(), diagnostic),
            plan,
            pending
        );
    }
}
