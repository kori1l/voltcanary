package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelRouting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AttemptMetadataWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"UNKNOWN_VALUE\"" })
    void malformedLedgerMetadataCannotBecomeTypedReservationState(String value) {
        assertThatThrownBy(() ->
            mapper.readValue("{\"purpose\":" + value + "}", AttemptLedger.Attempt.class)
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"reason\":" + value + "}", ModelRouting.Route.class)
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"precision\":" + value + "}", ModelRouting.Size.class)
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"estimate\":" + value + "}", AssistantProtocol.ContextSize.class)
        ).isInstanceOf(JsonMappingException.class);
    }

    @Test
    void canonicalExplanationsRemainTextAndContextEstimateKeepsItsWireName() throws Exception {
        var view = mapper.readValue(
            "{\"routeReason\":\"Qualified economical edit skill; context fits reserved output\"}",
            AssistantProtocol.BudgetStateAttemptsItem.class
        );
        assertThat(view.routeReason()).isEqualTo(
            "Qualified economical edit skill; context fits reserved output"
        );
        var context = mapper.readValue(
            "{\"utf8Bytes\":123,\"inputTokens\":123,\"estimate\":\"ESTIMATED\"}",
            AssistantProtocol.ContextSize.class
        );
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(context)).path("estimate").asText()
        ).isEqualTo("ESTIMATED");
    }
}
