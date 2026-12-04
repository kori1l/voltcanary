package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.security.ResourceAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResourceAccessDecisionResponseTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private String snapshot(String action) {
        return (
            "{\"workspaceId\":\"bb48489b-668f-453b-899d-b6a94f09db76\"," +
            "\"accountId\":\"ab48489b-668f-453b-899d-b6a94f09db76\"," +
            "\"userId\":\"cb48489b-668f-453b-899d-b6a94f09db76\"," +
            "\"action\":" +
            action +
            ",\"deviceIds\":[],\"fingerprint\":\"unchanged\"}"
        );
    }

    @Test
    void dottedActionAndAuthorityPinsSurviveTheHttpAdapter() throws Exception {
        var wire = mapper.readValue(
            snapshot("\"incident.ack\""),
            ResourceAccessDecisionResponse.class
        );
        var decision = wire.decision();
        assertThat(decision.action()).isEqualTo(ResourceAction.INCIDENT_ACK);
        assertThat(decision.workspaceId()).hasToString("bb48489b-668f-453b-899d-b6a94f09db76");
        assertThat(decision.accountId()).hasToString("ab48489b-668f-453b-899d-b6a94f09db76");
        assertThat(decision.userId()).hasToString("cb48489b-668f-453b-899d-b6a94f09db76");
        var encoded = mapper.readTree(
            mapper.writeValueAsBytes(ResourceAccessDecisionResponse.from(decision))
        );
        assertThat(encoded.path("action").asText()).isEqualTo("incident.ack");
        assertThat(encoded.path("fingerprint").asText()).isEqualTo("unchanged");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "1",
            "true",
            "\"0\"",
            "\"INCIDENT_ACK\"",
            "\"ADMIN\"",
            "\"unknown.read\"",
            "null",
        }
    )
    void malformedActionsCannotBecomeAnAuthorityDecision(String action) {
        assertThatThrownBy(() ->
            mapper.readValue(snapshot(action), ResourceAccessDecisionResponse.class).decision()
        ).isInstanceOfAny(JsonMappingException.class, NullPointerException.class);
    }
}
