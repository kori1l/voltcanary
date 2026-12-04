package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.PlanningQuestion;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.common.test.LanguageFixtures;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DashboardSourceChoiceRequiredTest {

    @Test
    void structuredSourceQuestionShowsAllActualOptionsWithoutChangingItsManualPolicy() {
        var question = new PlanningQuestion(
            List.of("sourceId"),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardSourceChoiceRequiredTest.sample1"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardSourceChoiceRequiredTest.sample2"
            ),
            Map.of(
                "sourceId",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardSourceChoiceRequiredTest.sample3"
                )
            )
        );
        var plan = new AgentPlan(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Create",
            "Choose source",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardSourceChoiceRequiredTest.sample4"
            ),
            List.of(),
            List.of(),
            Instant.now(),
            null,
            null,
            null,
            null,
            null,
            false,
            question
        );
        var context = new AuthorizedPlanningContext.Prepared(
            new AuthorizedPlanningContext.Scope(plan.userId(), UUID.randomUUID()),
            Map.of("name", "Bus"),
            List.of(
                new AuthorizedPlanningContext.ResourceRef(
                    "one",
                    PlanningResourceKind.DASHBOARD_DATA,
                    "one",
                    Map.of(
                        "requiresSourceChoice",
                        true,
                        "sourceChoiceLabel",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DashboardSourceChoiceRequiredTest.sample5"
                        ),
                        "externalSourceId",
                        "actual-A"
                    )
                ),
                new AuthorizedPlanningContext.ResourceRef(
                    "two",
                    PlanningResourceKind.DASHBOARD_DATA,
                    "two",
                    Map.of(
                        "requiresSourceChoice",
                        true,
                        "sourceChoiceLabel",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DashboardSourceChoiceRequiredTest.sample6"
                        ),
                        "externalSourceId",
                        "actual-B"
                    )
                )
            )
        );
        var result = DashboardSourceChoiceRequired.availableOptions(plan, context);
        assertThat(result.explanation()).contains(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardSourceChoiceRequiredTest.sample7"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardSourceChoiceRequiredTest.sample8"
            )
        );
        assertThat(result.clarification()).isEqualTo(question);
        assertThat(result.clarification().requiresExplicitChoice()).isTrue();
        assertThat(result.actions()).isEmpty();
        var unrelated = new AgentPlan(
            plan.id(),
            plan.userId(),
            plan.userMessage(),
            plan.summary(),
            plan.explanation(),
            List.of(),
            List.of(),
            plan.createdAt(),
            null,
            null,
            null,
            null,
            null,
            false,
            new PlanningQuestion(
                List.of("name"),
                "Bus",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardSourceChoiceRequiredTest.sample9"
                ),
                Map.of("name", "Bus")
            )
        );
        assertThat(DashboardSourceChoiceRequired.availableOptions(unrelated, context)).isSameAs(
            unrelated
        );
    }
}
