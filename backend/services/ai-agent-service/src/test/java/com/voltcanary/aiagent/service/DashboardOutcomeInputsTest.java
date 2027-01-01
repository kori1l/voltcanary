package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.DashboardOperation;
import com.voltcanary.aiagent.domain.DashboardOperationValues.HistoryView;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Period;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Position;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Width;
import com.voltcanary.aiagent.domain.outcome.ComposedDashboard;
import com.voltcanary.aiagent.domain.outcome.DashboardOutcomeVerifier;
import com.voltcanary.aiagent.domain.outcome.PreparedDefinition;
import com.voltcanary.aiagent.domain.outcome.VerificationCheck;
import com.voltcanary.aiagent.domain.outcome.VerificationFailure;
import com.voltcanary.aiagent.domain.outcome.VerificationInput;
import com.voltcanary.aiagent.domain.outcome.VerificationReport;
import com.voltcanary.aiagent.domain.outcome.VerificationStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** Real operation compiler output against the verifier; only owner preparation is a local stand-in. */
class DashboardOutcomeInputsTest {

    private static final String TURN = "persisted-turn";
    private static final Consumer<ObjectNode> UNCHANGED = definition -> {};
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<Map<String, Object>> panels = List.of(
        panel("map", "vehicle-map", null, "FULL", 8),
        panel("speed", "vehicle-value", "speedKmh", "THIRD", 1),
        panel("doors", "vehicle-value", "doors", "THIRD", 1),
        panel("history", "vehicle-timeline", "speedKmh", "FULL", 5)
    );

    @Test
    void everyEditOperationProducesAVerifiableOutcome() {
        for (var operations : List.<List<DashboardOperation>>of(
            List.of(new DashboardOperation.RenameWidget("a", "map", "Route")),
            List.of(new DashboardOperation.RenameDashboard("a", " Tram 4 ")),
            List.of(new DashboardOperation.Remove("a", List.of("doors"))),
            List.of(new DashboardOperation.AddNote("a", "Note", "Check the doors")),
            List.of(new DashboardOperation.ShowCurrent("a", "data_nextStop", null)),
            List.of(new DashboardOperation.SetData("a", "speed", "data_nextStop")),
            List.of(new DashboardOperation.Period("a", null, Period.LAST_6_HOURS)),
            List.of(new DashboardOperation.Period("a", List.of("history"), Period.LAST_6_HOURS)),
            List.of(new DashboardOperation.Resize("a", List.of("history"), Width.HALF, null, 50)),
            List.of(new DashboardOperation.Resize("a", List.of("map"), null, 6, null)),
            List.of(
                new DashboardOperation.Presentation(
                    "a",
                    List.of("ALL"),
                    List.of(
                        new DashboardOperation.SettingPatch("compact", true),
                        new DashboardOperation.SettingPatch("showTitle", null)
                    )
                )
            ),
            List.of(
                new DashboardOperation.Place(
                    "a",
                    List.of("speed", "doors"),
                    Position.AFTER,
                    "history"
                )
            ),
            List.of(
                new DashboardOperation.ShowHistory(
                    "a",
                    "data_doors",
                    null,
                    HistoryView.LINE,
                    Period.LAST_24_HOURS
                ),
                new DashboardOperation.RenameWidget("b", "@a", "Doors today"),
                new DashboardOperation.Place("c", List.of("@a"), Position.TOP, null),
                new DashboardOperation.Place("d", List.of("speed"), Position.TOP, null),
                new DashboardOperation.Remove("e", List.of("doors")),
                new DashboardOperation.Period("f", List.of("@a"), Period.LAST_1_HOUR)
            )
        )) {
            var report = verify(operations, UNCHANGED);
            assertThat(report.failures()).as("%s", operations).isEmpty();
            assertThat(report.status()).isEqualTo(VerificationStatus.APPLIED);
        }
    }

    @Test
    void reflowPermissionMatchesTheCompiler() {
        for (DashboardOperation operation : List.of(
            new DashboardOperation.RenameWidget("a", "map", "Route"),
            new DashboardOperation.SetData("a", "speed", "data_nextStop"),
            new DashboardOperation.Period("a", null, Period.LAST_6_HOURS),
            new DashboardOperation.Remove("a", List.of("doors")),
            new DashboardOperation.AddNote("a", "Note", "Text"),
            new DashboardOperation.Resize("a", List.of("map"), Width.HALF, null, null),
            new DashboardOperation.Place("a", List.of("speed"), Position.TOP, null)
        )) {
            var compiled = compile(List.of(operation));
            assertThat(DashboardOutcomeInputs.mask(compiled).permitsReflow())
                .as("%s", operation)
                .isEqualTo(compiled.responsiveReflow());
        }
    }

    @Test
    void repeatedShowReusesTheExistingWidgetAndIsAlreadySatisfied() {
        var report = verify(
            List.of(new DashboardOperation.ShowCurrent("a", "data_speedKmh", null)),
            UNCHANGED
        );
        assertThat(report.status()).isEqualTo(VerificationStatus.ALREADY_SATISFIED);
    }

    @Test
    void ownerResultThatIgnoresOrExceedsTheOperationIsRejected() {
        var setData = List.<DashboardOperation>of(
            new DashboardOperation.SetData("a", "speed", "data_nextStop")
        );
        var ignored = verify(setData, definition ->
            presentation(definition, "speed").put("vehicleField", "speedKmh")
        );
        assertThat(checks(ignored)).containsExactly(
            VerificationCheck.WIDGET_VALUE,
            VerificationCheck.EFFECT_PRESENT
        );

        var collateral = verify(setData, definition ->
            presentation(definition, "doors").put("vehicleField", "nextStop")
        );
        assertThat(collateral.failures()).anySatisfy(failure -> {
            assertThat(failure.check()).isEqualTo(VerificationCheck.WIDGET_FIELD_PRESERVED);
            assertThat(failure.widgetId()).isEqualTo("doors");
        });

        var title = List.<DashboardOperation>of(
            new DashboardOperation.RenameWidget("a", "map", "Route")
        );
        var rebound = verify(title, definition ->
            ((ObjectNode) widget(definition, "map").path("query")).put("sourceId", "feed-other")
        );
        assertThat(checks(rebound)).containsExactly(VerificationCheck.WIDGET_FIELD_PRESERVED);
    }

    @Test
    void sharedChartExpectsEveryRequestedDevice() {
        var operations = List.<DashboardOperation>of(
            new DashboardOperation.ShowHistory(
                "a",
                "data_temperature",
                null,
                HistoryView.LINE,
                null,
                List.of("second")
            )
        );
        assertThat(verify(operations, UNCHANGED).status()).isEqualTo(VerificationStatus.APPLIED);
        var partial = verify(operations, definition -> {
            for (var widget : definition.path("widgets"))
                if (widget.path("type").asText().equals("time-series")) {
                    (
                        (com.fasterxml.jackson.databind.node.ArrayNode) widget.at(
                            "/binding/deviceIds"
                        )
                    ).remove(1);
                    (
                        (com.fasterxml.jackson.databind.node.ArrayNode) widget.at("/query/series")
                    ).remove(1);
                }
        });
        assertThat(checks(partial)).containsExactly(
            VerificationCheck.WIDGET_VALUE,
            VerificationCheck.DASHBOARD_FIELD_PRESERVED
        );
    }

    @Test
    void unknownCompilerTokensAndHistoryOperationsFailClosed() {
        for (String target : List.of("map", "$dashboard")) {
            var result = new DashboardOperationCompiler.Result(
                Map.of(),
                Map.of(target, Set.of("query")),
                List.of(),
                false,
                null
            );
            assertThatThrownBy(() -> DashboardOutcomeInputs.mask(result)).isInstanceOf(
                IllegalArgumentException.class
            );
        }
        var restore = envelope(List.of(new DashboardOperation.Restore("a", 1)));
        var compiled = DashboardOperationCompiler.compile(restore, context(), TURN);
        assertThatThrownBy(() ->
            DashboardOutcomeInputs.outcomes(
                restore,
                compiled,
                context(),
                evidence(restore.operations()),
                mapper
            )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    private VerificationReport verify(
        List<DashboardOperation> operations,
        Consumer<ObjectNode> corrupt
    ) {
        var compiled = compile(operations);
        var candidate = prepare(compiled.intent());
        corrupt.accept(candidate);
        return DashboardOutcomeVerifier.verify(
            new VerificationInput(
                new PreparedDefinition(prepare(previous()), "base-digest"),
                new PreparedDefinition(candidate, "candidate-digest"),
                DashboardOutcomeInputs.mask(compiled),
                List.of(
                    new AssistantProtocol.Goal(
                        "goal",
                        "message",
                        "text",
                        GoalDisposition.PENDING,
                        null
                    )
                ),
                DashboardOutcomeInputs.outcomes(
                    envelope(operations),
                    compiled,
                    context(),
                    evidence(operations),
                    mapper
                ),
                List.of(),
                Set.of("message")
            )
        );
    }

    /** Every operation serves the only goal; the stand-in owner names sources "feed-<device>". */
    private static DashboardOutcomeInputs.Evidence evidence(List<DashboardOperation> operations) {
        return new DashboardOutcomeInputs.Evidence(
            operations
                .stream()
                .collect(
                    java.util.stream.Collectors.toMap(DashboardOperation::id, operation ->
                        Set.of("goal")
                    )
                ),
            Map.of("source-id", "feed-device-id")
        );
    }

    private DashboardOperationCompiler.Result compile(List<DashboardOperation> operations) {
        return DashboardOperationCompiler.compile(envelope(operations), context(), TURN);
    }

    private static DashboardOperationProtocol.Envelope envelope(
        List<DashboardOperation> operations
    ) {
        return new DashboardOperationProtocol.Envelope(
            DashboardOperationProtocol.VERSION,
            operations
        );
    }

    /** Resolves references as the composition compiler does, then composes the owner definition. */
    private ObjectNode prepare(Map<String, Object> intent) {
        var context = context();
        var resolved = new ArrayList<Map<String, Object>>();
        for (Object item : (List<?>) intent.get("widgets")) {
            var panel = new LinkedHashMap<String, Object>();
            DashboardDataReferences.resolve((Map<?, ?>) item, context).forEach((key, value) ->
                panel.put((String) key, value)
            );
            if (panel.get("deviceRefs") instanceof List<?> refs) panel.put(
                "deviceIds",
                deviceIds(refs)
            );
            resolved.add(panel);
        }
        return ComposedDashboard.definition(
            ((String) intent.get("name")).trim(),
            (String) intent.get("period"),
            deviceIds((List<?>) intent.get("deviceRefs")),
            resolved
        );
    }

    private static List<String> deviceIds(List<?> refs) {
        return refs
            .stream()
            .map(ref -> ref + "-id")
            .toList();
    }

    private Map<String, Object> previous() {
        return Map.of(
            "name",
            "Line",
            "period",
            "LAST_1_HOUR",
            "deviceRefs",
            List.of("device"),
            "widgets",
            panels
        );
    }

    private AuthorizedPlanningContext.Prepared context() {
        var settings = List.of(
            Map.of("key", "showTitle", "type", "BOOLEAN"),
            Map.of("key", "compact", "type", "AUTO_BOOLEAN")
        );
        var refs = new ArrayList<AuthorizedPlanningContext.ResourceRef>();
        for (String type : List.of("vehicle-map", "vehicle-value", "vehicle-timeline"))
            refs.add(
                ref(
                    "widget-" + type,
                    PlanningResourceKind.WIDGET_DESCRIPTOR,
                    type,
                    Map.of("settings", settings)
                )
            );
        refs.add(ref("device", PlanningResourceKind.DEVICE, "device-id", Map.of()));
        refs.add(ref("second", PlanningResourceKind.DEVICE, "second-id", Map.of()));
        refs.add(ref("source", PlanningResourceKind.SOURCE, "source-id", Map.of()));
        for (String field : List.of("speedKmh", "doors", "nextStop"))
            refs.add(
                ref(
                    "data_" + field,
                    PlanningResourceKind.DASHBOARD_DATA,
                    "choice_" + field,
                    Map.of(
                        "deviceId",
                        "device-id",
                        "deviceRef",
                        "device",
                        "sourceId",
                        "source-id",
                        "family",
                        "RECORDED_VEHICLE_FIELD",
                        "key",
                        field,
                        "views",
                        List.of(
                            Map.of("widgetType", "vehicle-value", "visualizations", List.of()),
                            Map.of(
                                "widgetType",
                                "vehicle-timeline",
                                "visualizations",
                                List.of("line", "list")
                            )
                        )
                    )
                )
            );
        for (String device : List.of("device", "second"))
            refs.add(
                ref(
                    device.equals("device") ? "data_temperature" : "data_second",
                    PlanningResourceKind.DASHBOARD_DATA,
                    "choice_temperature_" + device,
                    Map.of(
                        "deviceId",
                        device + "-id",
                        "deviceRef",
                        device,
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
        return new AuthorizedPlanningContext.Prepared(
            new AuthorizedPlanningContext.Scope(new UUID(0, 1), new UUID(0, 2)),
            Map.of(
                "name",
                "Line",
                "selectedDashboardDeviceRefs",
                List.of("device"),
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
        panel.put("title", key + " title");
        panel.put("deviceRefs", List.of("device"));
        panel.put("sourceRef", "source");
        if (field != null) panel.put("vehicleField", field);
        if (type.equals("vehicle-timeline")) panel.put("visualization", "line");
        panel.put("width", width);
        panel.put("height", height);
        return panel;
    }

    private static List<VerificationCheck> checks(VerificationReport report) {
        return report.failures().stream().map(VerificationFailure::check).toList();
    }

    private static ObjectNode presentation(ObjectNode definition, String id) {
        return (ObjectNode) widget(definition, id).path("presentation");
    }

    private static ObjectNode widget(ObjectNode definition, String id) {
        for (var widget : definition.path("widgets"))
            if (widget.path("id").asText().equals(id)) return (ObjectNode) widget;
        throw new AssertionError(id);
    }
}
