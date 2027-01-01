package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.llm.*;
import com.voltcanary.aiagent.model.*;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.*;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class DeviceIntentFixtureTest {

    @Test
    void frozenRussianProviderFixturesPassThroughSanitizerAndTypedCompiler() throws Exception {
        var mapper = new ObjectMapper();
        var fixture = mapper.readTree(
            getClass().getResourceAsStream("/evaluation/device-intent-ru-v1.json")
        );
        assertThat(fixture.path("cases").size()).isEqualTo(40);
        var actor = new AuthenticatedUser(
            UUID.randomUUID(),
            "fixture@example.invalid",
            UserRole.USER
        );
        var prepared = new AuthorizedPlanningContext.Prepared(
            new AuthorizedPlanningContext.Scope(actor.userId(), UUID.randomUUID()),
            Map.of(),
            List.of(
                new AuthorizedPlanningContext.ResourceRef(
                    "type-ref",
                    PlanningResourceKind.TYPE,
                    "FRIDGE",
                    Map.of(
                        "displayName",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DeviceIntentFixtureTest.sample1"
                        )
                    )
                )
            )
        );
        var sanitizer = new LlmPlanSanitizer(Clock.systemUTC());
        var compiler = new DeviceCreationCompiler();
        for (var row : fixture.path("cases")) {
            String message = row.path("message").asText();
            boolean clear = row.path("group").asText().equals("clear");
            String name = clear
                ? row.path("expected").path("name").asText()
                : row.path("group").asText().equals("unsafe")
                  ? LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceIntentFixtureTest.sample2"
                    )
                  : LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DeviceIntentFixtureTest.sample3"
                    );
            var fallback = new AgentPlan(
                UUID.randomUUID(),
                actor.userId(),
                message,
                "Fallback",
                "Fallback",
                List.of(),
                List.of(),
                Instant.now()
            );
            var draft = new LlmPlanDraft(
                "GEMINI",
                "fixture-small-model",
                "Stubbed provider intent",
                "Review",
                List.of(
                    new LlmActionDraft(
                        "CREATE_DEVICE",
                        "Create",
                        "Review",
                        Map.of("name", name, "deviceTypeRef", "type-ref")
                    )
                )
            );
            var result = compiler.compile(
                sanitizer.sanitize(actor, message, draft, fallback),
                prepared
            );
            assertThat(result.actions().size())
                .as(row.path("id").asText())
                .isEqualTo(clear ? 1 : 0);
            if (clear) {
                assertThat(
                    result.actions().getFirst().parameters()
                ).containsExactlyInAnyOrderEntriesOf(Map.of("name", name, "type", "FRIDGE"));
            }
        }
    }
}
