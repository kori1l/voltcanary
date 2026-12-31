package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.test.LanguageFixtures;
import com.voltcanary.common.web.JacksonRestClients;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeviceTaskContextTest {

    @Test
    void acceptsOriginalNameLabelAndPlainReplacementAnswers() {
        String original = LanguageFixtures.text(
            "ai-agent-service-ru-fixtures",
            "DeviceTaskContextTest.sample1"
        );
        var first = DeviceTaskContext.prepare(original, Map.of());
        assertThat(first).containsEntry("name", "HSL 67 — 0018-01092");
        for (String answer : List.of(
            LanguageFixtures.text("ai-agent-service-ru-fixtures", "DeviceTaskContextTest.sample2"),
            LanguageFixtures.text("ai-agent-service-ru-fixtures", "DeviceTaskContextTest.sample3"),
            "Bus 1"
        )) {
            var values = DeviceTaskContext.prepare(
                original,
                Map.of(
                    "originalDeviceRequest",
                    original,
                    "name",
                    "old",
                    "priorAssistantQuestion",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceTaskContextTest.sample4"
                    ),
                    "clarificationAnswers",
                    List.of("old", answer)
                )
            );
            assertThat(values.get("name")).isEqualTo(answer.replace("\"", ""));
        }
    }

    @Test
    void compilesTheKnownNameAndConnectionFromOriginalRequestOnly() {
        String original = LanguageFixtures.text(
            "ai-agent-service-ru-fixtures",
            "DeviceTaskContextTest.sample5"
        );
        var user = UUID.randomUUID();
        var action = new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_DEVICE,
            "create",
            "create",
            true,
            Map.of("name", "old", "deviceTypeRef", "vehicle")
        );
        var plan = new AgentPlan(
            UUID.randomUUID(),
            user,
            original +
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample6"
                ),
            "create",
            "create",
            List.of(),
            List.of(action),
            Instant.now()
        );
        var context = new AuthorizedPlanningContext.Prepared(
            new AuthorizedPlanningContext.Scope(user, UUID.randomUUID()),
            Map.of(
                "name",
                "Bus 1",
                "originalDeviceRequest",
                original,
                "deviceSetupCapabilities",
                List.of("HSL_HFP")
            ),
            List.of(
                new AuthorizedPlanningContext.ResourceRef(
                    "vehicle",
                    PlanningResourceKind.TYPE,
                    "VEHICLE",
                    Map.of("displayName", "Vehicle")
                )
            )
        );
        var compiled = new DeviceCreationCompiler().compile(plan, context);
        assertThat(compiled.actions()).hasSize(1);
        assertThat(compiled.actions().getFirst().parameters())
            .containsEntry("name", "Bus 1")
            .containsEntry(
                "connection",
                Map.of("provider", "HSL_HFP", "mode", "bus", "vehicleKey", "0012-02512")
            );
        assertThat(compiled.explanation()).contains("After confirmation");
    }

    @Test
    void ambiguousAndUnsupportedIdentitiesNeverBecomeNetworkTargets() {
        assertThatThrownBy(() ->
            DeviceConnectionIntent.hsl(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample8"
                )
            )
        ).isInstanceOf(IllegalArgumentException.class);
        assertThat(
            DeviceConnectionIntent.hsl(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample9"
                )
            )
        ).isEmpty();
        assertThat(
            DeviceTaskContext.prepare(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample10"
                ),
                Map.of()
            )
        ).doesNotContainKey("originalDeviceRequest");
        var routing = new DashboardPlanningContext(
            new AiAgentProperties(),
            JacksonRestClients.builder(),
            new PlanningInputGuard(),
            new ObjectMapper()
        );
        assertThat(
            routing.requested(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample11"
                )
            )
        ).isFalse();
        assertThat(
            routing.requested(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DeviceTaskContextTest.sample12"
                )
            )
        ).isTrue();
    }
}
