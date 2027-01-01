package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.adapter.PrimaryPlannerProjection;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.test.LanguageFixtures;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class ExplicitDashboardLookupTest {

    // Exact input from the archived DASH-02 reproducer.
    private static final UUID DASHBOARD_ID = UUID.fromString(
        "6fe46e26-daa6-4f11-b406-fccf9b81fc09"
    );
    private static final String FIXTURES = "ai-agent-service-ru-fixtures";
    private static final String MESSAGE = fixture("withId").formatted(DASHBOARD_ID);

    private static String fixture(String name) {
        return LanguageFixtures.text(FIXTURES, "ExplicitDashboardLookupTest." + name);
    }

    private static final String AUTHORIZATION = "Bearer fixture";
    private static final String PLANNER_RESPONSE = "plannerResponse";
    private static final String NAME = "Night shift";
    private static final String DECISIONS = "/$defs/plannerResponse/properties/decision/enum";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ProtocolValidator validator = new ProtocolValidator(mapper);
    private final RestClient.Builder builder = JacksonRestClients.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final AiAgentProperties properties = new AiAgentProperties();
    private final AuthorizedPlanningContext context = new AuthorizedPlanningContext(
        properties,
        builder,
        new PlanningInputGuard(),
        List.of(),
        new ObjectMapper()
    );

    @Test
    void exactMissingDashboardBecomesNonBindablePlannerEvidence() {
        expectRead().andRespond(withStatus(HttpStatus.NOT_FOUND));
        var result = context.dashboardLookup(MESSAGE, AUTHORIZATION).orElseThrow();
        assertThat(result.dashboardId()).isEqualTo(DASHBOARD_ID);
        assertThat(result.outcome()).isEqualTo(ExplicitDashboardLookup.Outcome.UNAVAILABLE);

        var request = plannerRequest();
        request.withArray("resourceChoices").add(mapper.valueToTree(result.evidence(mapper)));
        var projection = new PrimaryPlannerProjection(
            mapper,
            request,
            validator.projection(PLANNER_RESPONSE)
        );
        assertThat(
            projection.request().at("/resourceChoices/0/properties/bindingFields").isEmpty()
        ).isTrue();
        assertThat(projection.schema().at(DECISIONS).toString()).contains(
            PlannerDecision.TARGET_UNRESOLVED.name()
        );

        var response = mapper.valueToTree(
            new AssistantProtocol.PlannerResponse(
                AssistantProtocol.VERSION,
                "planner.response",
                PlannerDecision.TARGET_UNRESOLVED,
                fixture("unavailable"),
                null,
                List.of(),
                null,
                List.of(),
                List.of(),
                List.of()
            )
        );
        assertThat(projection.normalize(response, validator).path("steps").isEmpty()).isTrue();
        var withoutLookup = new PrimaryPlannerProjection(
            mapper,
            plannerRequest(),
            validator.projection(PLANNER_RESPONSE)
        );
        assertThatThrownBy(() -> withoutLookup.normalize(response, validator)).isInstanceOf(
            ModelProposalRejected.class
        );
        server.verify();
    }

    @Test
    void unavailableOwnerAndMissingDashboardProduceDifferentOutcomes() {
        expectRead().andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(
            context.dashboardLookup(MESSAGE, AUTHORIZATION).orElseThrow().outcome()
        ).isEqualTo(ExplicitDashboardLookup.Outcome.UNVERIFIED);
        server.verify();
    }

    @Test
    void theOwnersPermissionDecidesWhetherAFoundDashboardMayBeEdited() throws Exception {
        expectRead().andRespond(found(List.of("view", "edit")));
        expectRead().andRespond(found(List.of("view")));
        var editable = context.dashboardLookup(MESSAGE, AUTHORIZATION).orElseThrow();
        var readOnly = context.dashboardLookup(MESSAGE, AUTHORIZATION).orElseThrow();

        assertThat(editable.outcome()).isEqualTo(ExplicitDashboardLookup.Outcome.AVAILABLE);
        assertThat(editable.name()).isEqualTo(NAME);
        assertThat(
            editable.evidence(mapper).properties().path("requiredIntent").asText()
        ).isEqualTo(DashboardSkillContract.UPDATE);
        assertThat(readOnly.outcome()).isEqualTo(ExplicitDashboardLookup.Outcome.READ_ONLY);
        assertThat(readOnly.evidence(mapper).properties().has("requiredIntent")).isFalse();
        assertThat(context.dashboardLookup(fixture("withoutId"), AUTHORIZATION)).isEmpty();
        server.verify();
    }

    private ResponseCreator found(List<String> permissions) throws Exception {
        return withSuccess(
            mapper.writeValueAsString(
                Map.of(
                    "dashboard",
                    Map.of("id", DASHBOARD_ID, "name", NAME),
                    "permissions",
                    permissions
                )
            ),
            MediaType.APPLICATION_JSON
        );
    }

    private ResponseActions expectRead() {
        return server
            .expect(
                requestTo(
                    properties.getServices().getDashboardBaseUrl() + "/dashboards/" + DASHBOARD_ID
                )
            )
            .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION));
    }

    private ObjectNode plannerRequest() {
        var request = mapper.createObjectNode().put("message", MESSAGE);
        request.putObject("planSummary").putArray("steps");
        request.putArray("resourceChoices");
        request.putArray("facts");
        return request;
    }
}
