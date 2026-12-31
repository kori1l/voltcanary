package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Trusted registry and receipt types, independent of the model's routing proposal. */
public record PlannerBindingScope(
    Map<String, Map<String, String>> inputs,
    Map<String, String> facts
) {
    public PlannerBindingScope {
        var copied = new TreeMap<String, Map<String, String>>();
        inputs.forEach((intent, fields) ->
            copied.put(intent, Collections.unmodifiableMap(new TreeMap<>(fields)))
        );
        inputs = Collections.unmodifiableMap(copied);
        facts = Collections.unmodifiableMap(new TreeMap<>(facts));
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
        for (var step : proposal.path("steps")) {
            for (var input : step.path("inputs")) {
                if (!BindingKind.FACT_REF.wireValue().equals(input.at("/binding/kind").asText())) {
                    continue;
                }
                String expected = inputType(
                    step.path("intentId").asText(),
                    input.path("field").asText()
                );
                if (expected == null) {
                    continue;
                }
                String actual = facts.get(input.at("/binding/factId").asText());
                if (!expected.equals(actual)) {
                    throw new ModelProposalRejected(
                        proposal,
                        "FACT_BINDING_TYPE_MISMATCH: " +
                            step.path("intentId").asText() +
                            "." +
                            input.path("field").asText() +
                            " requires " +
                            expected +
                            ", but the selected fact has type " +
                            actual +
                            ". Use compatible factBindingTypes/inputBindingTypes or leave optional routing inputs empty. A selected dashboard review is the work subject, not a device binding."
                    );
                }
            }
        }
    }
}
