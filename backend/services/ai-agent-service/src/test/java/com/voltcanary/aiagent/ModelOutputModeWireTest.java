package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptOutputMode;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModelOutputModeWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = { "JSON_TEXT", "STRICT_JSON", "NATIVE_TOOLS", "EMBEDDING" })
    void existingLedgerJsonRetainsItsShapeAndIndependentOutputKind(String output) throws Exception {
        String phase = output.equals("EMBEDDING") ? "EMBEDDING" : "STEP";
        String reason = output.equals("EMBEDDING") ? "DEPLOYMENT_EMBEDDING" : "PINNED_EXPLICIT";
        String purpose = output.equals("EMBEDDING") ? "CATALOGUE_QUERY" : "PRIMARY";
        String persisted = """
        {"callId":"bb48489b-668f-453b-899d-b6a94f09db76","phase":"%s","stepId":"step",
        "requestDigest":"digest","policyId":"policy","policyVersion":"1","skillVersion":"1",
        "schemaVersion":"assistant-v2","contextVersion":"context","purpose":"%s",
        "route":{"candidate":{"providerId":"provider","modelConfigId":"model","qualificationId":null,
        "contextWindow":128000,"maxInputTokens":112000,"maxOutputTokens":1000,"outputMode":"%s",
        "priceSnapshotId":null},"size":{"inputTokens":10,"outputTokens":10,"bytes":10,"precision":"ESTIMATED"},
        "costMicros":1000,"price":null,"reason":"%s"}}
        """.formatted(phase, purpose, output, reason);
        var restored = mapper.readValue(persisted, AttemptLedger.Attempt.class);
        assertThat(restored.route().candidate().outputMode().name()).isEqualTo(output);
        assertThat(mapper.readTree(mapper.writeValueAsBytes(restored))).isEqualTo(
            mapper.readTree(persisted)
        );
        if (restored.route().candidate().outputMode() == ModelAttemptOutputMode.EMBEDDING) {
            assertThatThrownBy(() ->
                restored.route().candidate().outputMode().modelCallMode()
            ).isInstanceOf(IllegalStateException.class);
        } else {
            assertThat(restored.route().candidate().outputMode().modelCallMode().name()).isEqualTo(
                output
            );
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "1", "true", "\"0\"", "\"EMBEDDING\"", "\"AUTO\"", "\"json_text\"" }
    )
    void malformedOrLedgerOnlyOutputKindsCannotEnterCanonicalCandidates(String output) {
        assertThatThrownBy(() ->
            mapper.readValue("{\"outputMode\":" + output + "}", AssistantProtocol.Candidate.class)
        ).isInstanceOf(JsonMappingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"JSON_TEXT\"", "\"STOP\"", "\"pinned\"" })
    void malformedOrForeignRoutingModesCannotEnterPolicyOrPreferences(String mode) {
        assertThatThrownBy(() ->
            mapper.readValue("{\"mode\":" + mode + "}", AssistantProtocol.RoutingPolicy.class)
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"mode\":" + mode + "}", AssistantProtocol.RoutingPreference.class)
        ).isInstanceOf(JsonMappingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"PINNED\"", "\"JSON_TEXT\"", "\"stop\"" })
    void malformedOrForeignPricePoliciesCannotEnterRouting(String behavior) {
        assertThatThrownBy(() ->
            mapper.readValue(
                "{\"unknownPriceBehavior\":" + behavior + "}",
                AssistantProtocol.RoutingPolicy.class
            )
        ).isInstanceOf(JsonMappingException.class);
    }
}
