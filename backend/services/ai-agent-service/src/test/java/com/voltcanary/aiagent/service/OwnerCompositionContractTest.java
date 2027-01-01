package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.domain.DashboardOperationValues.HistoryView;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Period;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Position;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Width;
import com.voltcanary.aiagent.domain.outcome.ComposedDashboard;
import com.voltcanary.aiagent.domain.outcome.VerificationCheck;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.RefinementOutcomeType;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.web.JacksonRestClients;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;

/**
 * Assistant half of the recorded composition contract. dashboard-service proves with its real preparation
 * that it answers these requests with these definitions; this test proves that operations produce the
 * requests and that the verifier accepts the owner's answers. Record a change in both services together.
 */
class OwnerCompositionContractTest {

    private static final String CONTRACT = "/contracts/dashboard-composition.json";
    private static final String OWNER = "http://dashboards";
    private static final String BASE_CASE = "base";
    private static final String SOURCE_CASE = "other_source";
    private static final String GOAL = "goal";
    private static final String MESSAGE = "message";
    private static final String BUS = "00000000-0000-4000-8000-000000000001";
    private static final String TRAM = "00000000-0000-4000-8000-000000000002";
    private static final String MAIN_SOURCE = "00000000-0000-4000-8000-000000000011";
    private static final String SPARE_SOURCE = "00000000-0000-4000-8000-000000000012";
    private static final UUID TURN = new UUID(0, 7);

    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonNode contract = read();

    @TestFactory
    List<DynamicTest> everyOperationIsVerifiedAgainstTheOwnersRealDefinition() {
        return edits()
            .entrySet()
            .stream()
            .map(edit ->
                DynamicTest.dynamicTest(edit.getKey(), () ->
                    assertThat(
                        verify(edit.getKey(), edit.getValue(), response -> {})
                            .outcome()
                            .type()
                    ).isEqualTo(RefinementOutcomeType.APPLIED)
                )
            )
            .toList();
    }

    @Test
    void localStandInComposesTheSameDefinitionsAsTheOwner() {
        for (var recorded : contract.path("cases")) {
            var request = recorded.path("request");
            assertThat(
                (JsonNode) ComposedDashboard.definition(
                    request.path("name").asText(),
                    request.path("period").asText(),
                    mapper.convertValue(request.path("deviceIds"), new TypeReference<>() {}),
                    mapper.convertValue(
                        request.path("widgets"),
                        new TypeReference<List<Map<String, Object>>>() {}
                    ),
                    externalSources(recorded)
                )
            )
                .as(recorded.path("name").asText())
                .isEqualTo(recorded.at("/response/definition"));
        }
    }

    @Test
    void definitionThatKeepsTheOldSourceIsRejected() {
        assertThatThrownBy(() ->
            verify(SOURCE_CASE, edits().get(SOURCE_CASE), response -> {
                for (var widget : response.at("/definition/widgets")) {
                    if (widget.path("id").asText().equals("speed")) {
                        ((ObjectNode) widget.path("query")).put("sourceId", external(MAIN_SOURCE));
                    }
                }
            })
        ).isInstanceOfSatisfying(StepPreparationFailure.class, failure -> {
            assertThat(failure.diagnostic().fieldPaths()).contains("widgets/speed/query/sourceId");
            assertThat(failure.outcome().orElseThrow().failedChecks()).contains(
                VerificationCheck.WIDGET_VALUE.name()
            );
        });
    }

    private Map<String, List<DashboardOperation>> edits() {
        var result = new LinkedHashMap<String, List<DashboardOperation>>();
        result.put(
            "names_and_period",
            List.of(
                new DashboardOperation.RenameWidget("a", "map", "Route"),
                new DashboardOperation.RenameDashboard("b", "Bus and tram"),
                new DashboardOperation.Period("c", null, Period.LAST_6_HOURS)
            )
        );
        result.put(
            SOURCE_CASE,
            List.of(new DashboardOperation.SetData("a", "speed", "data_spare_speed"))
        );
        result.put(
            "shared_history",
            List.of(
                new DashboardOperation.ShowHistory(
                    "a",
                    "data_temperature",
                    null,
                    HistoryView.LINE,
                    Period.LAST_24_HOURS,
                    List.of("tram")
                )
            )
        );
        result.put(
            "layout",
            List.of(
                new DashboardOperation.Place("a", List.of("speed", "doors"), Position.TOP, null),
                new DashboardOperation.Resize("b", List.of("map"), Width.HALF, 6, null),
                new DashboardOperation.Remove("c", List.of("history"))
            )
        );
        result.put(
            "display",
            List.of(
                new DashboardOperation.Presentation(
                    "a",
                    List.of("speed"),
                    List.of(
                        new DashboardOperation.SettingPatch("showTitle", false),
                        new DashboardOperation.SettingPatch("compact", true)
                    )
                ),
                new DashboardOperation.AddNote("b", "Notes", "Check the doors")
            )
        );
        return result;
    }

    private OrchestrationPorts.Refinement verify(
        String name,
        List<DashboardOperation> operations,
        Consumer<ObjectNode> fault
    ) {
        var context = context();
        var base = prepare(BASE_CASE, previous(), context, response -> {});
        var envelope = new DashboardOperationProtocol.Envelope(
            DashboardOperationProtocol.VERSION,
            operations
        );
        var compiled = DashboardOperationCompiler.compile(envelope, context, TURN.toString());
        var plan = prepare(name, compiled.intent(), context, fault);
        var goals = new DashboardGoalScope(
            List.of(
                new AssistantProtocol.Goal(GOAL, MESSAGE, "text", GoalDisposition.PENDING, null)
            ),
            Set.of(),
            Set.of(MESSAGE)
        );
        var served = new LinkedHashMap<String, Set<String>>();
        operations.forEach(operation -> served.put(operation.id(), Set.of(GOAL)));
        return new DashboardRefinement(
            mapper,
            new PlanStore.Stored(
                base,
                context.scope().accountId(),
                1,
                "digest",
                Instant.MAX,
                ReviewedPlanStatus.READY,
                null,
                List.of()
            ),
            goals,
            TURN
        ).verify(plan, envelope, compiled, context, served);
    }

    /** The real assistant request, answered with the owner's recorded response to exactly that request. */
    private AgentPlan prepare(
        String name,
        Map<String, Object> intent,
        AuthorizedPlanningContext.Prepared context,
        Consumer<ObjectNode> fault
    ) {
        var recorded = recorded(name);
        var response = recorded.path("response").<ObjectNode>deepCopy();
        fault.accept(response);
        var properties = new AiAgentProperties();
        properties.getServices().setDashboardBaseUrl(OWNER);
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server
            .expect(requestTo(OWNER + "/dashboards/composition/prepare"))
            .andExpect(content().json(recorded.path("request").toString(), JsonCompareMode.STRICT))
            .andRespond(withSuccess(response.toString(), MediaType.APPLICATION_JSON));
        var action = new AgentAction(
            TURN,
            AgentTool.CREATE_DASHBOARD,
            "title",
            "description",
            true,
            intent
        );
        var plan = new AgentPlan(
            TURN,
            context.scope().userId(),
            "message",
            "summary",
            "explanation",
            List.of(),
            List.of(action),
            Instant.EPOCH
        );
        var prepared = new DashboardCompositionCompiler(properties, builder, mapper).compile(
            plan,
            context,
            action,
            "Bearer owner"
        );
        server.verify();
        return prepared;
    }

    private JsonNode recorded(String name) {
        for (var item : contract.path("cases")) {
            if (item.path("name").asText().equals(name)) {
                return item;
            }
        }
        throw new AssertionError("No recorded owner response for " + name);
    }

    private static Map<String, String> externalSources(JsonNode recorded) {
        var result = new LinkedHashMap<String, String>();
        for (var device : recorded.at("/response/devices")) {
            for (var source : device.path("sources")) {
                result.put(source.path("id").asText(), source.path("sourceId").asText());
            }
        }
        return result;
    }

    private String external(String sourceId) {
        return externalSources(recorded(BASE_CASE)).get(sourceId);
    }

    private JsonNode read() {
        try (var input = getClass().getResourceAsStream(CONTRACT)) {
            return mapper.readTree(input);
        } catch (IOException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    private static Map<String, Object> previous() {
        return Map.of(
            "name",
            "Line 4",
            "period",
            "LAST_1_HOUR",
            "deviceRefs",
            List.of("bus"),
            "widgets",
            List.of(
                panel("map", "vehicle-map", null, "FULL", 8),
                panel("speed", "vehicle-value", "speedKmh", "THIRD", 1),
                panel("doors", "vehicle-value", "transport.doorsOpen", "THIRD", 1),
                panel("history", "vehicle-timeline", "speedKmh", "FULL", 5)
            )
        );
    }

    private static Map<String, Object> panel(
        String key,
        String type,
        String field,
        String width,
        int height
    ) {
        var panel = new LinkedHashMap<String, Object>();
        panel.put("key", key);
        panel.put("type", type);
        panel.put("title", "Panel " + key);
        panel.put("deviceRefs", List.of("bus"));
        panel.put("sourceRef", "main");
        if (field != null) {
            panel.put("vehicleField", field);
        }
        if (type.equals("vehicle-timeline")) {
            panel.put("visualization", "line");
        }
        panel.put("width", width);
        panel.put("height", height);
        return panel;
    }

    private static AuthorizedPlanningContext.Prepared context() {
        var settings = List.of(
            Map.of("key", "showTitle", "type", "BOOLEAN"),
            Map.of("key", "compact", "type", "AUTO_BOOLEAN")
        );
        var refs = new ArrayList<AuthorizedPlanningContext.ResourceRef>();
        for (String type : List.of("vehicle-map", "vehicle-value", "vehicle-timeline")) {
            refs.add(
                ref(
                    type,
                    PlanningResourceKind.WIDGET_DESCRIPTOR,
                    type,
                    Map.of("settings", settings)
                )
            );
        }
        refs.add(ref("bus", PlanningResourceKind.DEVICE, BUS, Map.of()));
        refs.add(ref("tram", PlanningResourceKind.DEVICE, TRAM, Map.of()));
        refs.add(ref("main", PlanningResourceKind.SOURCE, MAIN_SOURCE, Map.of()));
        refs.add(ref("spare", PlanningResourceKind.SOURCE, SPARE_SOURCE, Map.of()));
        refs.add(
            ref(
                "data_spare_speed",
                PlanningResourceKind.DASHBOARD_DATA,
                "choice_spare_speed",
                Map.of(
                    "deviceId",
                    BUS,
                    "deviceRef",
                    "bus",
                    "sourceId",
                    SPARE_SOURCE,
                    "family",
                    "RECORDED_VEHICLE_FIELD",
                    "key",
                    "speedKmh",
                    "views",
                    List.of(Map.of("widgetType", "vehicle-value", "visualizations", List.of()))
                )
            )
        );
        for (var device : Map.of("bus", BUS, "tram", TRAM).entrySet()) {
            refs.add(
                ref(
                    device.getKey().equals("bus") ? "data_temperature" : "data_tram_temperature",
                    PlanningResourceKind.DASHBOARD_DATA,
                    "choice_temperature_" + device.getKey(),
                    Map.of(
                        "deviceId",
                        device.getValue(),
                        "deviceRef",
                        device.getKey(),
                        "family",
                        "REGISTERED_NUMERIC_METRIC",
                        "key",
                        "temperatureC",
                        "unit",
                        "C",
                        "views",
                        List.of(
                            Map.of("widgetType", "time-series", "visualizations", List.of("line"))
                        )
                    )
                )
            );
        }
        return new AuthorizedPlanningContext.Prepared(
            new AuthorizedPlanningContext.Scope(new UUID(0, 1), new UUID(0, 2)),
            Map.of(
                "name",
                "Line 4",
                "selectedDashboardDeviceRefs",
                List.of("bus"),
                "previousDashboardIntent",
                previous()
            ),
            refs
        );
    }

    private static AuthorizedPlanningContext.ResourceRef ref(
        String ref,
        PlanningResourceKind kind,
        String id,
        Map<String, Object> summary
    ) {
        return new AuthorizedPlanningContext.ResourceRef(ref, kind, id, summary);
    }
}
