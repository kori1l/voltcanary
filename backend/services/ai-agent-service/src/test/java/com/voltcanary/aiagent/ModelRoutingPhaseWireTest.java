package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.routing.RoutedModelCalls;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModelRoutingPhaseWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void selectionPhaseRetainsItsCurrentWireName() throws Exception {
        var selection = mapper.readValue(
            "{\"profileId\":\"current\",\"phase\":\"STEP\",\"previousModel\":null,\"outputIncludingReasoning\":64,\"framingAllowance\":8}",
            RoutedModelCalls.Selection.class
        );
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(selection)).path("phase").asText()
        ).isEqualTo("STEP");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "1",
            "true",
            "\"0\"",
            "\"step\"",
            "\"EMBEDDING\"",
            "\"SUCCEEDED\"",
            "\"UNKNOWN\"",
        }
    )
    void ledgerOnlyPhasesAndMalformedScalarsCannotEnterRoutingSelectionOrProfiles(String phase) {
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"profileId\":\"current\",\"phase\":" + phase + "}",
                RoutedModelCalls.Selection.class
            )
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"profileId\":\"current\",\"intentIds\":[],\"phases\":[" +
                    phase +
                    "],\"candidates\":[],\"allowEscalation\":false}",
                AssistantProtocol.RoutingPolicyProfilesItem.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }
}
