package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

class HslQuestionRoutingTest {

    @Test
    void sourceSkillInstructionValidatesVehicleKeyAndHandlesAnIndependentExportRequest() {
        var mapper = new ObjectMapper();
        var entry = PrimarySkillPackages.build(mapper, new ProtocolValidator(mapper), List.of())
            .stream()
            .filter(skill ->
                AgentTool.CREATE_DATA_SOURCE.name().equals(
                    skill.manifest().path("intentId").asText()
                )
            )
            .findFirst()
            .orElseThrow();
        var command = entry.schemas().get(entry.manifest().path("commandSchemaId").asText());
        var pattern = command
            .path("properties")
            .path(HslReviewTarget.SOURCE_KEY_FIELD)
            .path("pattern")
            .asText();

        assertThat(pattern).isEqualTo(HslReviewTarget.VEHICLE_KEY_PATTERN);
        assertThat(entry.manifest().at("/instructions/text").asText()).contains(
            pattern,
            "external server",
            "return UNSUPPORTED",
            "Do not repeat the vehicle-number question"
        );
    }
}
