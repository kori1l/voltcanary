package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.plan.GraphRejection;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Trusted registry and receipt types, independent of the model's routing proposal. */
public record PlannerBindingScope(
    Map<String, Map<String, String>> inputs,
    Map<String, String> facts,
    Map<String, Map<String, String>> outputs,
    Map<String, String> stepIntents
) {
    /** Names the binding source, which the shared graph code does not distinguish. */
    private enum TypeMismatch {
        FACT_BINDING_TYPE_MISMATCH,
        OUTPUT_BINDING_TYPE_MISMATCH,
    }

    public PlannerBindingScope {
        inputs = typesByIntent(inputs);
        facts = Collections.unmodifiableMap(new TreeMap<>(facts));
        outputs = typesByIntent(outputs);
        stepIntents = Collections.unmodifiableMap(new TreeMap<>(stepIntents));
    }

    /** Input and fact types only; producer outputs then stay with canonical graph admission. */
    public PlannerBindingScope(Map<String, Map<String, String>> inputs, Map<String, String> facts) {
        this(inputs, facts, Map.of(), Map.of());
    }

    private static Map<String, Map<String, String>> typesByIntent(
        Map<String, Map<String, String>> types
    ) {
        var copied = new TreeMap<String, Map<String, String>>();
        types.forEach((intent, fields) ->
            copied.put(intent, Collections.unmodifiableMap(new TreeMap<>(fields)))
        );
        return Collections.unmodifiableMap(copied);
    }

    public static PlannerBindingScope unscoped() {
        return new PlannerBindingScope(Map.of(), Map.of());
    }

    public String inputType(String intent, String field) {
        return inputs.getOrDefault(intent, Map.of()).get(field);
    }

    public ObjectNode projectInput(
        ObjectMapper mapper,
        JsonNode input,
        String type,
        JsonNode offeredFacts
    ) {
        var result = input.<ObjectNode>deepCopy();
        if (type.isEmpty()) {
            return result;
        }
        var variants = (ArrayNode) result.at("/properties/binding/oneOf");
        for (int i = variants.size() - 1; i >= 0; i--) {
            var variant = variants.get(i);
            if (
                !BindingKind.FACT_REF.wireValue().equals(
                    variant.at("/properties/kind/const").asText()
                )
            ) {
                continue;
            }
            var ids = mapper.createArrayNode();
            for (var fact : offeredFacts) {
                String id = fact.path("factId").asText();
                if (type.equals(facts.get(id))) {
                    ids.add(id);
                }
            }
            if (ids.isEmpty()) {
                variants.remove(i);
            } else {
                ((ObjectNode) variant.at("/properties/factId")).set("enum", ids);
            }
        }
        return result;
    }

    public void validate(JsonNode proposal) {
        var producers = new TreeMap<>(stepIntents);
        for (var step : proposal.path("steps")) {
            producers.put(step.path("stepId").asText(), step.path("intentId").asText());
        }
        for (var step : proposal.path("steps")) {
            for (var input : step.path("inputs")) {
                String intent = step.path("intentId").asText();
                String field = input.path("field").asText();
                String expected = inputType(intent, field);
                if (expected == null) {
                    continue;
                }
                String kind = input.at("/binding/kind").asText();
                if (BindingKind.FACT_REF.wireValue().equals(kind)) {
                    validateFact(proposal, input.path("binding"), intent + "." + field, expected);
                } else if (BindingKind.STEP_OUTPUT.wireValue().equals(kind)) {
                    validateOutput(
                        proposal,
                        input.path("binding"),
                        intent + "." + field,
                        expected,
                        producers
                    );
                }
            }
        }
    }

    private void validateFact(JsonNode proposal, JsonNode binding, String target, String expected) {
        String actual = facts.get(binding.path("factId").asText());
        if (!expected.equals(actual)) {
            throw new ModelProposalRejected(
                proposal,
                TypeMismatch.FACT_BINDING_TYPE_MISMATCH +
                    ": " +
                    target +
                    " requires " +
                    expected +
                    ", but the selected fact has type " +
                    actual +
                    ". Use compatible factBindingTypes/inputBindingTypes or leave optional routing inputs empty. A selected dashboard review is the work subject, not a device binding."
            );
        }
    }

    /** An unknown producer is a dependency error, reported by the graph checks with exact step IDs. */
    private void validateOutput(
        JsonNode proposal,
        JsonNode binding,
        String target,
        String expected,
        Map<String, String> producers
    ) {
        String step = binding.path("stepId").asText();
        String producer = producers.get(step);
        if (producer == null) {
            return;
        }
        var declared = outputs.get(producer);
        if (declared == null) {
            return;
        }
        String key = binding.path("outputKey").asText();
        String actual = declared.get(key);
        if (expected.equals(actual)) {
            return;
        }
        var compatible = declared
            .entrySet()
            .stream()
            .filter(output -> expected.equals(output.getValue()))
            .map(Map.Entry::getKey)
            .toList();
        throw new ModelProposalRejected(
            proposal,
            (actual == null
                ? GraphRejection.UNKNOWN_OUTPUT_KEY.name()
                : TypeMismatch.OUTPUT_BINDING_TYPE_MISMATCH.name()) +
                ": " +
                target +
                " requires " +
                expected +
                ", but step " +
                step +
                " (" +
                producer +
                (actual == null
                    ? ") declares no output " + key
                    : ") declares " + key + " as " + actual) +
                ". Compatible outputKeys of that step are " +
                compatible +
                ". Use one of them, or omit this input."
        );
    }
}
