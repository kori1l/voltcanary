package com.voltcanary.aiagent.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiModelConfig;
import com.voltcanary.aiagent.llm.AiResolvedModel;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import com.voltcanary.aiagent.service.PrimarySkillPackages;
import java.util.List;
import org.junit.jupiter.api.Test;

class DashboardStepGuidanceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void theModelIsToldThatADeviceWithoutReadingsCanJoinACommonChart() throws Exception {
        assertThat(instructions(true, false))
            .contains(DashboardStepGuidance.OWN_PART)
            .contains(DashboardStepGuidance.DEVICE_WITHOUT_READINGS);
    }

    @Test
    void theExceptionIsOmittedWhenItCannotApply() throws Exception {
        for (var devices : List.of(new boolean[] { true, true }, new boolean[] { false })) {
            assertThat(instructions(devices))
                .contains(DashboardStepGuidance.OWN_PART)
                .doesNotContain(DashboardStepGuidance.DEVICE_WITHOUT_READINGS);
        }
    }

    private String instructions(boolean... hasMetrics) throws Exception {
        var validator = new ProtocolValidator(mapper);
        var skill = PrimarySkillPackages.build(mapper, validator, List.of())
            .stream()
            .filter(pkg ->
                DashboardSkillContract.CREATE.equals(pkg.manifest().path("intentId").asText())
            )
            .findFirst()
            .orElseThrow();
        var config = new AiModelConfig();
        config.setModelId("fixture");
        var request = mapper
            .createObjectNode()
            .put("kind", "step.request")
            .put("intentId", DashboardSkillContract.CREATE);
        var context = request
            .putArray("loadResults")
            .addObject()
            .put("loaderId", "workflow.context")
            .putObject("data")
            .putObject("context");
        context.putArray("dashboardDataChoices");
        var devices = context.putArray("dashboardDevices");
        for (boolean value : hasMetrics) {
            devices.addObject().put("hasMetrics", value);
        }
        var body = new PrimaryModelTransport(
            mapper,
            new AiResolvedModel(null, config, "unused"),
            null,
            null
        ).serialize(
            request,
            skill.schemas().get(skill.manifest().path("outputSchemaId").asText()),
            ModelOutputMode.STRICT_JSON
        );
        return mapper.readTree(body).path("instructions").asText();
    }
}
