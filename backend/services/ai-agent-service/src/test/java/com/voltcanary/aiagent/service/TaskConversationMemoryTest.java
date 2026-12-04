package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.model.PlanningQuestion;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TaskConversationMemoryTest {

    @Test
    void dashboardForThisBusStartsADashboardTaskRatherThanAnotherDevice() {
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample1"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample2"
            ),
            "Create for this bus a dashboard",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample3"
            )
        )) {
            assertThat(DeviceTaskContext.requested(message)).as(message).isFalse();
            assertThat(DashboardPlanningContext.recognizesDashboard(message)).as(message).isTrue();
        }
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample4"
            ),
            "Create a device and then a dashboard"
        )) {
            assertThat(DeviceTaskContext.requested(message)).as(message).isTrue();
        }
        for (String message : List.of(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample5"
            ),
            "Create a data source for this device",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample6"
            ),
            "Create a simulator config for a device",
            "Create a demo device",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample7"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample8"
            )
        )) {
            assertThat(DeviceTaskContext.requested(message)).as(message).isFalse();
        }
    }

    @Test
    void preservesStructuredQuestionFromProviderJsonThroughPlanSerialization() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var parser = new com.voltcanary.aiagent.llm.adapter.JsonPlanParser(mapper);
        var draft = parser.parse(
            "test",
            "test-model",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample9"
            )
        );
        var user = new com.voltcanary.aiagent.security.AuthenticatedUser(
            java.util.UUID.randomUUID(),
            "memory@example.test",
            UserRole.USER
        );
        var fallback = new com.voltcanary.aiagent.model.AgentPlan(
            java.util.UUID.randomUUID(),
            user.userId(),
            "Request",
            "Fallback",
            "Fallback",
            List.of(),
            List.of(),
            java.time.Instant.now()
        );
        var plan = new com.voltcanary.aiagent.llm.LlmPlanSanitizer().sanitize(
            user,
            "Request",
            draft,
            fallback
        );
        assertThat(plan.clarification()).isEqualTo(draft.clarification());
        assertThat(plan.explanation()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "TaskConversationMemoryTest.sample10"
            )
        );
    }

    @Test
    void identifiesKnownIntentFieldsWithoutReadingQuestionWording() {
        var context = Map.<String, Object>of(
            "previousDashboardIntent",
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "TaskConversationMemoryTest.sample11"
                ),
                "period",
                "LAST_24_HOURS",
                "widgets",
                List.of("map", "speed")
            )
        );
        assertThat(
            TaskConversationMemory.asksKnown(
                new PlanningQuestion(
                    List.of("name"),
                    "Any reply",
                    "Any label",
                    Map.of("name", "Other")
                ),
                context
            )
        ).isTrue();
        assertThat(
            TaskConversationMemory.asksKnown(
                new PlanningQuestion(
                    List.of("period"),
                    "Any reply",
                    "Any label",
                    Map.of("period", "LAST_1_HOUR")
                ),
                context
            )
        ).isTrue();
        assertThat(
            TaskConversationMemory.asksKnown(
                new PlanningQuestion(
                    List.of("newField"),
                    "Any reply",
                    "Any label",
                    Map.of("newField", "Other")
                ),
                context
            )
        ).isFalse();
        assertThat(DashboardModelContext.forModel(context)).containsEntry(
            "taskMemory",
            TaskConversationMemory.facts(context)
        );
    }
}
