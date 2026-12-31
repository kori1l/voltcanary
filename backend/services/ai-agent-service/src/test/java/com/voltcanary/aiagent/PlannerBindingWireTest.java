package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlannerBindingWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{\"kind\":\"literal\",\"value\":{\"deviceId\":\"retained\"}}",
            "{\"kind\":\"fact_ref\",\"factId\":\"fact-1\"}",
            "{\"kind\":\"step_output\",\"stepId\":\"step-1\",\"outputKey\":\"reviewId\"}",
        }
    )
    void canonicalPolymorphicBindingsRetainTheirWireBytesAndValues(String json) throws Exception {
        var input = mapper.readTree(json);
        var binding = mapper.treeToValue(input, AssistantProtocol.Binding.class);
        JsonNode output = mapper.valueToTree(binding);
        assertThat(output).isEqualTo(input);
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "1", "true", "\"0\"", "\"LITERAL\"", "\"resource_refs\"", "\"UNKNOWN\"" }
    )
    void canonicalBindingCannotAcceptOrdinalsOrPlannerOnlyReferences(String kind) {
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"kind\":" + kind + ",\"value\":true}",
                AssistantProtocol.Binding.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"plan\"", "\"PREPARED\"", "\"UNKNOWN\"" })
    void plannerDecisionCannotAcceptAWorkerOutcomeOrCoercedScalar(String decision) {
        assertThatThrownBy(() -> mapper.readValue(decision, PlannerDecision.class)).isInstanceOf(
            JsonMappingException.class
        );
    }

    @Test
    void programmaticBindingCannotMislabelItsVariant() {
        assertThatThrownBy(() ->
            new AssistantProtocol.BindingLiteral(BindingKind.FACT_REF, mapper.valueToTree(true))
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
