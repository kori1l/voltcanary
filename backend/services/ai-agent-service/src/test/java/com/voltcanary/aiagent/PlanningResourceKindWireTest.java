package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PlanningResourceKindWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @CsvSource({
        "device,DEVICE",
        "location,LOCATION",
        "alert,ALERT",
        "rule,RULE",
        "type,TYPE",
        "template,TEMPLATE",
        "metric,METRIC",
        "widget-descriptor,WIDGET_DESCRIPTOR",
        "dashboard-data,DASHBOARD_DATA",
        "source,SOURCE",
        "dashboard,DASHBOARD",
        "dataset,DATASET",
        "native-review,NATIVE_REVIEW",
    })
    void existingResourceRowsKeepTheirExactJsonVocabulary(
        String wire,
        PlanningResourceKind expected
    ) throws Exception {
        var json =
            "{\"ref\":\"selection\",\"kind\":\"" +
            wire +
            "\",\"resourceId\":\"identity\",\"summary\":{\"name\":\"Label\"}}";
        var resource = mapper.readValue(json, ResourceRef.class);
        assertThat(resource.kind()).isEqualTo(expected);
        assertThat(mapper.readTree(mapper.writeValueAsBytes(resource))).isEqualTo(
            mapper.readTree(json)
        );

        var outputJson = "{\"resourceKind\":\"" + wire + "\"}";
        var output = mapper.readValue(outputJson, IntentPlans.Output.class);
        assertThat(output.resourceKind()).isEqualTo(expected);
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(output)).path("resourceKind").asText()
        ).isEqualTo(wire);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "\"0\"", "\"DEVICE\"", "\"unknown-resource\"" })
    void malformedPersistedKindsCannotBecomeResourceAuthority(String value) {
        assertThatThrownBy(() ->
            mapper.readValue("{\"kind\":" + value + "}", ResourceRef.class)
        ).isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"resourceKind\":" + value + "}", IntentPlans.Output.class)
        ).isInstanceOf(JsonMappingException.class);
    }

    @Test
    void nonResourceOutputsStillHaveNoResourceIdentity() throws Exception {
        var output = mapper.readValue(
            "{\"key\":\"summary\",\"resourceKind\":null}",
            IntentPlans.Output.class
        );
        assertThat(output.resourceKind()).isNull();
        assertThat(
            mapper.readTree(mapper.writeValueAsBytes(output)).path("resourceKind").isNull()
        ).isTrue();
        assertThatThrownBy(() ->
            mapper.readValue("{\"kind\":null}", ResourceRef.class)
        ).isInstanceOf(JsonMappingException.class);
    }
}
