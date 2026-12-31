package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import com.voltcanary.common.web.JacksonRestClients;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class DashboardPreparationRepairTest {

    @Test
    void actualPreparationDiagnosticTriggersSameTaskRepairAndExplicitNameOutranksSuggestedDefault() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "tram@example.test", UserRole.USER);
        var scope = new AuthorizedPlanningContext.Scope(user.userId(), UUID.randomUUID());
        var ref = new AuthorizedPlanningContext.ResourceRef(
            "tram-ref",
            PlanningResourceKind.DEVICE,
            UUID.randomUUID().toString(),
            Map.of("name", "Tram")
        );
        var contexts = mock(AuthorizedPlanningContext.class);
        when(contexts.prepare(eq(user), eq("Bearer owner"), any(), any())).thenAnswer(call ->
            new AuthorizedPlanningContext.Prepared(scope, call.getArgument(3), List.of(ref))
        );
        var catalogue = mock(DashboardPlanningContext.class);
        when(catalogue.requested(any())).thenReturn(true);
        when(catalogue.enrich(any(), any(), eq("Bearer owner"))).thenAnswer(call ->
            call.getArgument(0)
        );
        var planner = mock(ActionPlanner.class);
        var draft = new AgentPlan(
            UUID.randomUUID(),
            user.userId(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample1"
            ),
            "Draft",
            "Review",
            List.of(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DASHBOARD,
                    "Draft",
                    "Review",
                    true,
                    Map.of(
                        "name",
                        "Wrong suggested default",
                        "deviceRefs",
                        List.of("tram-ref"),
                        "widgets",
                        List.of(
                            Map.of(
                                "key",
                                "doors",
                                "type",
                                "vehicle-timeline",
                                "title",
                                LanguageFixtures.text(
                                    "ai-agent-service-ru-fixtures",
                                    "DashboardPreparationRepairTest.sample2"
                                ),
                                "vehicleField",
                                "transport.doorsOpen",
                                "visualization",
                                "line"
                            )
                        )
                    )
                )
            ),
            Instant.now()
        );
        when(planner.plan(eq(user), any(), any(), isNull(), isNull())).thenReturn(draft);
        var properties = new AiAgentProperties();
        properties.getServices().setDashboardBaseUrl("http://dashboards");
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server
            .expect(requestTo("http://dashboards/dashboards/composition/prepare"))
            .andExpect(
                content().json(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardPreparationRepairTest.sample3"
                    )
                )
            )
            .andRespond(
                withSuccess(
                    "{\"status\":\"NEEDS_INPUT\",\"diagnostics\":[\"Incompatible field parameters\"]}",
                    MediaType.APPLICATION_JSON
                )
            );
        server
            .expect(requestTo("http://dashboards/dashboards/composition/prepare"))
            .andRespond(
                withSuccess(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardPreparationRepairTest.sample4"
                    ),
                    MediaType.APPLICATION_JSON
                )
            );
        var compiler = new DashboardCreationCompiler(properties, builder, new ObjectMapper());
        var service = new CreationTaskPlanning(
            planner,
            contexts,
            catalogue,
            mock(DeviceCreationCompiler.class),
            compiler,
            new PlanningInputGuard(),
            new ObjectMapper()
        );
        var result = service.prepare(
            user,
            draft.userMessage(),
            Map.of(
                "clarificationAnswers",
                List.of(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardPreparationRepairTest.sample5"
                    )
                )
            ),
            null,
            null,
            "Bearer owner"
        );
        assertThat(result.plan().actions()).hasSize(1);
        assertThat(result.context().context()).containsEntry(
            "name",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample6"
            )
        );
        var captured = ArgumentCaptor.forClass(Map.class);
        verify(planner, times(2)).plan(eq(user), any(), captured.capture(), isNull(), isNull());
        assertThat(captured.getAllValues().get(1).get("compositionRepair").toString()).contains(
            "Incompatible field parameters"
        );
        server.verify();
    }

    @Test
    void repairIsBoundedAndFailureKeepsTheNameAndPendingChangeForTheNextReply() {
        var user = new AuthenticatedUser(UUID.randomUUID(), "tram@example.test", UserRole.USER);
        var scope = new AuthorizedPlanningContext.Scope(user.userId(), UUID.randomUUID());
        var input = Map.<String, Object>of(
            "name",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample7"
            ),
            "originalDashboardRequest",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample8"
            ),
            "clarificationAnswers",
            List.of(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardPreparationRepairTest.sample9"
                )
            ),
            "previousDashboardIntent",
            Map.of(
                "name",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardPreparationRepairTest.sample10"
                ),
                "widgets",
                List.of(Map.of("key", "map"))
            )
        );
        var contexts = mock(AuthorizedPlanningContext.class);
        when(contexts.prepare(eq(user), eq("Bearer owner"), any(), any())).thenAnswer(call ->
            new AuthorizedPlanningContext.Prepared(scope, call.getArgument(3), List.of())
        );
        var catalogue = mock(DashboardPlanningContext.class);
        when(catalogue.requested(any())).thenReturn(true);
        when(catalogue.enrich(any(), any(), eq("Bearer owner"))).thenAnswer(call ->
            call.getArgument(0)
        );
        var plan = new AgentPlan(
            UUID.randomUUID(),
            user.userId(),
            "Update dashboard",
            "Update",
            "Update",
            List.of(),
            List.of(
                new AgentAction(
                    UUID.randomUUID(),
                    AgentTool.CREATE_DASHBOARD,
                    "Update",
                    "Update",
                    true,
                    Map.of("widgetEdits", List.of())
                )
            ),
            Instant.now()
        );
        var planner = mock(ActionPlanner.class);
        when(planner.plan(eq(user), any(), any(), isNull(), isNull())).thenReturn(plan);
        var compiler = mock(DashboardCreationCompiler.class);
        when(compiler.compile(any(), any(), eq(true), eq("Bearer owner"))).thenThrow(
            new DashboardPreparationRejected("Invalid vehicle metric")
        );
        var service = new CreationTaskPlanning(
            planner,
            contexts,
            catalogue,
            mock(DeviceCreationCompiler.class),
            compiler,
            new PlanningInputGuard(),
            new ObjectMapper()
        );
        var result = service.prepare(user, plan.userMessage(), input, null, null, "Bearer owner");
        assertThat(result.plan().actions()).isEmpty();
        verify(planner, times(3)).plan(eq(user), any(), any(), isNull(), isNull());
        var remembered = new PlanClarifications(
            mock(PlanStore.class),
            contexts,
            new PlanningInputGuard(),
            Clock.systemUTC()
        ).remember(result.context(), result.plan(), input, 2, UUID.randomUUID(), List.of());
        var state = (Map<?, ?>) remembered.context().get("_clarification");
        var values = (Map<?, ?>) state.get("input");
        assertThat(values.get("name")).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample11"
            )
        );
        assertThat(values.get("pendingDashboardChange")).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample12"
            )
        );
        assertThat(values.get("originalDashboardRequest")).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardPreparationRepairTest.sample13"
            )
        );
    }
}
