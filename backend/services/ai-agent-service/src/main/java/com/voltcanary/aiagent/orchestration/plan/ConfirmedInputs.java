package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingFactRef;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingLiteral;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.BindingStepOutput;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Fact;
import com.voltcanary.aiagent.orchestration.contract.FactConfirmation;
import com.voltcanary.aiagent.orchestration.contract.ParameterOrigin;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class ConfirmedInputs {

    /** A fact names its receipt as the review followed by the action that produced it. */
    public static final String RECEIPT_ACTION_SEPARATOR = ":";

    private final OrchestrationPorts.Receipts receipts;

    public Map<String, JsonNode> resolve(
        IntentPlans.State state,
        String stepId,
        OrchestrationPorts.Session session
    ) {
        var step = state.step(stepId);
        for (String dependency : step.dependsOn()) {
            if (!(state.step(dependency).status() == StepStatus.SUCCEEDED)) {
                throw reject("DEPENDENCY_NOT_CONFIRMED");
            }
        }
        var result = new LinkedHashMap<String, JsonNode>();
        for (var input : step.inputs()) {
            JsonNode value;
            if (input.binding() instanceof BindingLiteral literal) {
                value = literal.value().deepCopy();
            } else if (input.binding() instanceof BindingFactRef ref) {
                var confirmed = state
                    .facts()
                    .stream()
                    .filter(item -> item.fact().factId().equals(ref.factId()))
                    .findFirst()
                    .orElseThrow(() -> reject("FACT_UNAVAILABLE"));
                if (confirmed.fact().confirmation() != FactConfirmation.CONFIRMED) {
                    throw reject("FACT_NOT_CONFIRMED");
                }
                if (confirmed.output() == null) {
                    if (!confirmed.fact().origin().confirmsWithoutReceipt()) {
                        throw reject("FACT_PROVENANCE_INVALID");
                    }
                    value = confirmed.fact().value().deepCopy();
                } else {
                    value = receipts.output(confirmed.output(), session);
                }
            } else if (input.binding() instanceof BindingStepOutput output) {
                if (!(state.step(output.stepId()).status() == StepStatus.SUCCEEDED)) {
                    throw reject("DEPENDENCY_NOT_CONFIRMED");
                }
                var binding = state
                    .outputs()
                    .getOrDefault(output.stepId(), List.of())
                    .stream()
                    .filter(item -> item.key().equals(output.outputKey()))
                    .findFirst()
                    .orElseThrow(() -> reject("OUTPUT_UNAVAILABLE"));
                value = receipts.output(binding, session);
            } else {
                throw reject("BINDING_UNSUPPORTED");
            }
            result.put(input.field(), value);
        }
        return Map.copyOf(result);
    }

    public IntentPlans.Confirmed fact(
        IntentPlans.Output output,
        String factId,
        String sourceMessage,
        OrchestrationPorts.Session session
    ) {
        var value = receipts.output(output, session);
        return new IntentPlans.Confirmed(
            new Fact(
                factId,
                output.key(),
                value,
                ParameterOrigin.DOMAIN_RECEIPT,
                sourceMessage,
                output.reviewId() + RECEIPT_ACTION_SEPARATOR + output.actionId(),
                FactConfirmation.CONFIRMED
            ),
            output.type(),
            output
        );
    }
}
