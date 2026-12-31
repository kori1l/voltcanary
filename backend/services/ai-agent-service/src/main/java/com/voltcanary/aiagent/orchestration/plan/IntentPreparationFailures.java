package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import java.util.List;
import java.util.Map;

/** Failure classification and durable-state projection; never retries provider or domain work. */
final class IntentPreparationFailures {

    private static final int MAX_FAILURE_STACK_FRAMES = 5;
    private static final int MAX_FAILURE_CODE_CHARACTERS = 160;
    private static final java.util.regex.Pattern FAILURE_CODE = java.util.regex.Pattern.compile(
        "[A-Z0-9_:.]{1," + MAX_FAILURE_CODE_CHARACTERS + "}"
    );

    record Result(IntentPlans.State state, String reply) {}

    static Result resolve(
        IntentPlans.Token token,
        IntentPlans.State state,
        String selectedStep,
        RuntimeException failure,
        AssistantTraceRecorder traces,
        AssistantTraceRecorder.Correlation correlation
    ) {
        boolean budgetStop =
            failure instanceof com.voltcanary.aiagent.orchestration.routing.ModelRouting.Stop;
        String code =
            failure instanceof StepPreparationFailure preparation
                ? preparation.diagnostic().code()
                : failure instanceof IntentPlans.Rejected || budgetStop
                  ? failure.getMessage()
                  : "PREPARATION_FAILED";
        if (
            failure instanceof IllegalArgumentException &&
            failure.getMessage() != null &&
            FAILURE_CODE.matcher(failure.getMessage()).matches()
        ) code = failure.getMessage();
        try {
            traces.append(
                correlation,
                token.primaryCallId(),
                "PREPARATION",
                "FAILED",
                code,
                null,
                Map.of(
                    "failureType",
                    failure.getClass().getSimpleName(),
                    "locations",
                    java.util.Arrays.stream(failure.getStackTrace())
                        .filter(frame -> frame.getClassName().startsWith("com.voltcanary."))
                        .limit(MAX_FAILURE_STACK_FRAMES)
                        .map(
                            frame ->
                                frame.getClassName() +
                                "." +
                                frame.getMethodName() +
                                ":" +
                                frame.getLineNumber()
                        )
                        .toList()
                )
            );
        } catch (RuntimeException diagnosticFailure) {
            /* A diagnostic failure must never replay provider or domain work. */
        }
        String category =
            failure instanceof StepPreparationFailure preparation
                ? preparation.diagnostic().category()
                : code.startsWith("PROVIDER_")
                  ? "PROVIDER"
                  : failure instanceof
                          com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected
                    ? "MODEL_FORMAT"
                    : budgetStop
                      ? "BUDGET"
                      : code.equals("CONTEXT_DEPENDENCY_UNAVAILABLE")
                        ? "DEPENDENCY"
                        : code.startsWith("CONTEXT_")
                          ? "CONTEXT"
                          : "INVALID_PLAN";
        var diagnostic =
            failure instanceof StepPreparationFailure preparation
                ? preparation.diagnostic()
                : new AssistantProtocol.Diagnostic(
                      category,
                      code,
                      AssistantMessages.REQUEST_SAVED_NO_AUTOMATIC_RETRY_WAS_PERFORMED.text(),
                      List.of(),
                      false
                  );
        if (selectedStep != null) state = IntentPlans.replace(
            state,
            IntentPlans.step(
                state.step(selectedStep),
                StepStatus.FAILED,
                state.step(selectedStep).reviewId(),
                state.step(selectedStep).receiptId(),
                diagnostic
            ),
            PlanStatus.FAILED,
            state.pendingQuestion()
        );
        else state = state.revise(
            state.revision(),
            PlanStatus.FAILED,
            state.steps(),
            state.goals(),
            state.facts(),
            state.pendingQuestion(),
            state.focus(),
            state.skills(),
            state.reviews(),
            state.outputs()
        );
        if (
            selectedStep != null &&
            failure instanceof StepPreparationFailure rejected &&
            rejected.outcome().isPresent()
        ) state = IntentPlans.outcome(state, selectedStep, rejected.outcome().get());
        return new Result(state, diagnostic.message() + " (" + code + ")");
    }
}
