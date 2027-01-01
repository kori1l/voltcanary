package com.voltcanary.aiagent.domain.outcome;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.voltcanary.aiagent.domain.DashboardOperationValues.Width;
import com.voltcanary.aiagent.domain.DashboardWidgetRole;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Expected IDs and values are written by hand; nothing here comes from the operation compiler. */
class DashboardOutcomeVerifierTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String GOAL = "goal-1";
    private static final String MESSAGE = "message-1";
    private static final AssistantProtocol.Goal PENDING = goal(
        GOAL,
        MESSAGE,
        GoalDisposition.PENDING,
        null
    );

    private final Map<String, Object> map = panel("map", "vehicle-map", "FULL", 8);
    private final Map<String, Object> speed = panel(
        "speed",
        "vehicle-value",
        "THIRD",
        1,
        "vehicleField",
        "speedKmh"
    );
    private final Map<String, Object> doors = panel(
        "doors",
        "vehicle-value",
        "THIRD",
        1,
        "vehicleField",
        "doors"
    );
    private final Map<String, Object> chart = panel(
        "chart",
        "time-series",
        "FULL",
        5,
        "metric",
        "temperatureC",
        "unit",
        "C",
        "visualization",
        "line"
    );
    private final List<Map<String, Object>> basePanels = List.of(map, speed, doors, chart);
    private final ObjectNode base = dashboard(basePanels);

    @Test
    void titleEditIsAppliedAndReportsOnlyTheVerifiedDifference() {
        var report = verify(
            dashboard(List.of(with(map, "title", "Route"), speed, doors, chart)),
            edits("map", WidgetField.TITLE),
            value("map", WidgetField.TITLE, "Route")
        );
        assertThat(report.failures()).isEmpty();
        assertThat(report.status()).isEqualTo(VerificationStatus.APPLIED);
        assertThat(report.acceptsNewReview()).isTrue();
        assertThat(report.baseDigest()).isEqualTo("base-digest");
        assertThat(report.candidateDigest()).isEqualTo("candidate-digest");
        assertThat(report.differences()).containsExactly(
            new DashboardDifference(
                DashboardDifference.Kind.WIDGET_FIELD,
                "map",
                null,
                List.of("title"),
                TextNode.valueOf("map title"),
                TextNode.valueOf("Route")
            )
        );
    }

    @Test
    void titleEditCannotChangeAnyOtherPartOfTheTargetedWidget() {
        for (var hidden : List.<Map.Entry<String, Consumer<ObjectNode>>>of(
            Map.entry("query.sourceId", widget -> query(widget).put("sourceId", "foreign")),
            Map.entry("binding.deviceIds", widget ->
                ((ArrayNode) widget.at("/binding/deviceIds")).set(0, TextNode.valueOf("other"))
            ),
            Map.entry("query.time.preset", widget ->
                ((ObjectNode) widget.at("/query/time")).put("preset", "LAST_7_DAYS")
            ),
            Map.entry("presentation.showTitle", widget ->
                ((ObjectNode) widget.path("presentation")).put("showTitle", true)
            ),
            Map.entry("query.sourceId", widget -> query(widget).putNull("sourceId")),
            Map.entry("payload.extra", widget ->
                ((ObjectNode) widget.path("payload")).put("extra", 1)
            ),
            Map.entry("type", widget -> widget.put("type", "context-note"))
        )) {
            var candidate = dashboard(List.of(with(map, "title", "Route"), speed, doors, chart));
            hidden.getValue().accept(widget(candidate, "map"));
            var report = verify(
                candidate,
                edits("map", WidgetField.TITLE),
                value("map", WidgetField.TITLE, "Route")
            );
            assertThat(report.status()).isEqualTo(VerificationStatus.REJECTED);
            assertThat(report.failures()).contains(
                VerificationFailure.widget(
                    VerificationCheck.WIDGET_FIELD_PRESERVED,
                    "map",
                    List.of(hidden.getKey().split("\\."))
                )
            );
        }
    }

    @Test
    void untargetedNeighbourMustStayEqualIncludingItsQuery() {
        var candidate = dashboard(List.of(with(map, "title", "Route"), speed, doors, chart));
        ((ObjectNode) widget(candidate, "doors").path("presentation")).put(
            "vehicleField",
            "speedKmh"
        );
        var report = verify(
            candidate,
            edits("map", WidgetField.TITLE),
            value("map", WidgetField.TITLE, "Route")
        );
        assertThat(checks(report)).containsExactly(VerificationCheck.WIDGET_FIELD_PRESERVED);
        assertThat(report.failures().getFirst().widgetId()).isEqualTo("doors");
        assertThat(report.failures().getFirst().fault()).isEqualTo(
            VerificationFault.UNEXPECTED_CHANGE
        );
    }

    @Test
    void editOfTheWrongWidgetFailsEvenWhenTheWriterMaskDescribesThatWidget() {
        var report = verify(
            dashboard(List.of(map, speed, doors, with(chart, "title", "Speed now"))),
            edits("chart", WidgetField.TITLE),
            value("speed", WidgetField.TITLE, "Speed now")
        );
        assertThat(checks(report)).containsExactlyInAnyOrder(
            VerificationCheck.WIDGET_VALUE,
            VerificationCheck.CHANGE_REQUESTED
        );
        assertThat(report.failures().getFirst().goalIds()).containsExactly(GOAL);
    }

    @Test
    void removalMustBeExact() {
        var mask = mask(Map.of("doors", WidgetChanges.removed()));
        var removed = new ExpectedOutcome.WidgetRemoved("doors");
        assertThat(verify(dashboard(List.of(map, speed, chart)), mask, removed).status()).isEqualTo(
            VerificationStatus.APPLIED
        );

        var extra = verify(dashboard(List.of(map, chart)), mask, removed);
        assertThat(checks(extra)).containsExactly(VerificationCheck.REMOVAL_REQUESTED);
        assertThat(extra.failures().getFirst().widgetId()).isEqualTo("speed");

        var wrong = verify(dashboard(List.of(map, doors, chart)), mask, removed);
        assertThat(checks(wrong)).contains(
            VerificationCheck.WIDGET_REMOVED,
            VerificationCheck.REMOVAL_REQUESTED
        );

        // The writer mask alone cannot justify a second removal.
        var hidden = verify(
            dashboard(List.of(map, chart)),
            mask(Map.of("doors", WidgetChanges.removed(), "speed", WidgetChanges.removed())),
            removed
        );
        assertThat(checks(hidden)).containsExactly(VerificationCheck.REMOVAL_REQUESTED);

        var unknown = verify(base, mask, new ExpectedOutcome.WidgetRemoved("missing"));
        assertThat(checks(unknown)).containsExactly(
            VerificationCheck.WIDGET_REMOVED,
            VerificationCheck.EFFECT_PRESENT
        );
    }

    @Test
    void creationNeedsTheRequestedRoleAndCannotDuplicateAnExistingView() {
        var stop = panel("stop", "vehicle-value", "THIRD", 1, "vehicleField", "nextStop");
        var mask = mask(Map.of("stop", WidgetChanges.created()));
        var role = new ExpectedOutcome.WidgetRole("stop", DashboardWidgetRole.CURRENT);
        assertThat(
            verify(
                dashboard(List.of(map, speed, doors, chart, stop)),
                mask,
                role,
                value("stop", WidgetField.VEHICLE_FIELD, "nextStop")
            ).status()
        ).isEqualTo(VerificationStatus.APPLIED);

        var history = with(stop, "type", "vehicle-timeline");
        assertThat(
            checks(verify(dashboard(List.of(map, speed, doors, chart, history)), mask, role))
        ).containsExactly(VerificationCheck.WIDGET_ROLE);

        var duplicate = with(stop, "vehicleField", "doors");
        assertThat(
            checks(verify(dashboard(List.of(map, speed, doors, chart, duplicate)), mask, role))
        ).containsExactly(VerificationCheck.EXISTING_WIDGET_REUSED);

        var unrequested = with(stop, "key", "surprise");
        assertThat(
            checks(verify(dashboard(List.of(map, speed, doors, chart, unrequested)), mask, role))
        ).containsExactly(VerificationCheck.WIDGET_PRESENT, VerificationCheck.CREATION_REQUESTED);
    }

    @Test
    void initialCreationHasNoBaseButStillNeedsRequestedWidgets() {
        var candidate = dashboard(List.of(map));
        var mask = mask(Map.of("map", WidgetChanges.created()));
        var role = new ExpectedOutcome.WidgetRole("map", DashboardWidgetRole.MAP);
        var created = DashboardOutcomeVerifier.verify(
            input(null, candidate, mask, List.of(PENDING), role)
        );
        assertThat(created.status()).isEqualTo(VerificationStatus.APPLIED);
        assertThat(created.baseDigest()).isNull();
        assertThat(
            checks(
                DashboardOutcomeVerifier.verify(
                    input(null, dashboard(List.of(map, speed)), mask, List.of(PENDING), role)
                )
            )
        ).containsExactly(VerificationCheck.CREATION_REQUESTED);
    }

    @Test
    void topInsertionMayPushOtherPanelsDownWithoutReorderingThem() {
        var report = verify(
            dashboard(List.of(speed, doors, map, chart)),
            mask(Map.of("speed", changes(WidgetField.ORDER), "doors", changes(WidgetField.ORDER))),
            new ExpectedOutcome.WidgetOrder(List.of("speed", "doors", "map", "chart"))
        );
        assertThat(report.failures()).isEmpty();
        assertThat(report.status()).isEqualTo(VerificationStatus.APPLIED);
        assertThat(report.differences()).allMatch(
            difference -> difference.kind() == DashboardDifference.Kind.LAYOUT_PLACEMENT
        );
    }

    @Test
    void moveCannotReorderAnUntargetedWidget() {
        var report = verify(
            dashboard(List.of(speed, chart, map, doors)),
            edits("speed", WidgetField.ORDER),
            new ExpectedOutcome.WidgetOrder(List.of("speed", "map"))
        );
        assertThat(checks(report)).containsOnly(
            VerificationCheck.WIDGET_SEQUENCE_PRESERVED,
            VerificationCheck.LAYOUT_ORDER_PRESERVED
        );
    }

    @ParameterizedTest
    @EnumSource(DashboardBreakpoint.class)
    void requestedOrderIsCheckedAtEveryBreakpoint(DashboardBreakpoint breakpoint) {
        var candidate = dashboard(List.of(speed, map, doors, chart));
        layouts(candidate).set(
            breakpoint.wireValue(),
            layouts(base).path(breakpoint.wireValue()).deepCopy()
        );
        var report = verify(
            candidate,
            edits("speed", WidgetField.ORDER),
            new ExpectedOutcome.WidgetOrder(List.of("speed", "map"))
        );
        assertThat(report.failures()).containsExactly(
            new VerificationFailure(
                VerificationCheck.WIDGET_ORDER,
                null,
                breakpoint,
                List.of(),
                Set.of(GOAL)
            )
        );
    }

    @Test
    void resizeChangesOnlyTheTargetSizeAndLaterPositions() {
        var mask = edits("doors", WidgetField.WIDTH, WidgetField.HEIGHT);
        var outcomes = new ExpectedOutcome[] {
            new ExpectedOutcome.WidgetWidth("doors", Width.HALF),
            new ExpectedOutcome.WidgetHeight("doors", 3),
        };
        var resized = with(with(doors, "width", "HALF"), "height", 3);
        assertThat(
            verify(dashboard(List.of(map, speed, resized, chart)), mask, outcomes).status()
        ).isEqualTo(VerificationStatus.APPLIED);

        var neighbour = verify(
            dashboard(List.of(map, with(speed, "height", 2), resized, chart)),
            mask,
            outcomes
        );
        assertThat(checks(neighbour)).containsOnly(VerificationCheck.LAYOUT_SIZE_PRESERVED);
        assertThat(neighbour.failures()).allMatch(failure -> "speed".equals(failure.widgetId()));

        var ignored = verify(
            dashboard(List.of(map, speed, with(doors, "width", "HALF"), chart)),
            mask,
            outcomes
        );
        assertThat(checks(ignored)).containsOnly(VerificationCheck.WIDGET_SIZE);
        assertThat(ignored.failureCount()).isEqualTo(DashboardBreakpoint.values().length);
    }

    @Test
    void widgetsBeforeTheFirstChangeKeepTheirExactPosition() {
        var candidate = dashboard(List.of(map, speed, doors, with(chart, "height", 6)));
        placement(candidate, "desktop", "speed").put("x", 4);
        placement(candidate, "desktop", "doors").put("x", 8);
        var report = verify(
            candidate,
            edits("chart", WidgetField.HEIGHT),
            new ExpectedOutcome.WidgetHeight("chart", 6)
        );
        assertThat(checks(report)).containsOnly(VerificationCheck.LAYOUT_POSITION_PRESERVED);
        assertThat(report.failures())
            .extracting(VerificationFailure::widgetId)
            .containsExactly("speed", "doors");
    }

    @Test
    void presentationEditCannotRepackTheGrid() {
        var candidate = dashboard(List.of(with(map, "title", "Route"), speed, doors, chart));
        placement(candidate, "tablet", "chart").put("h", 4);
        var report = verify(
            candidate,
            edits("map", WidgetField.TITLE),
            value("map", WidgetField.TITLE, "Route")
        );
        assertThat(report.failures()).containsExactly(
            VerificationFailure.layout(
                VerificationCheck.LAYOUT_PRESERVED,
                DashboardBreakpoint.TABLET,
                null
            )
        );
        assertThat(report.failures().getFirst().fault()).isEqualTo(
            VerificationFault.LAYOUT_CONFLICT
        );
    }

    @ParameterizedTest
    @CsvSource({
        "chart, x, 1, LAYOUT_BOUNDS",
        "chart, y, -1, LAYOUT_BOUNDS",
        "chart, h, 13, LAYOUT_BOUNDS",
        "chart, w, 0, LAYOUT_BOUNDS",
        "chart, y, 2147483647, LAYOUT_GAP",
        "chart, y, 8, LAYOUT_OVERLAP",
        "chart, y, 10, LAYOUT_GAP",
    })
    void createdWidgetNeedsValidGeometry(
        String id,
        String coordinate,
        int value,
        VerificationCheck expected
    ) {
        var candidate = dashboard(basePanels);
        placement(candidate, "desktop", id).put(coordinate, value);
        var report = DashboardOutcomeVerifier.verify(
            input(
                prepared(dashboard(List.of(map, speed, doors)), "base-digest"),
                candidate,
                mask(Map.of("chart", WidgetChanges.created())),
                List.of(PENDING),
                new ExpectedOutcome.WidgetRole("chart", DashboardWidgetRole.HISTORY)
            )
        );
        assertThat(checks(report)).contains(expected);
        assertThat(report.status()).isEqualTo(VerificationStatus.REJECTED);
    }

    @Test
    void unreadableLayoutsAndIdentitiesAreRejectedBeforeComparison() {
        for (var corrupt : List.<Consumer<ObjectNode>>of(
            value -> layouts(value).remove("mobile"),
            value -> layouts(value).putArray("watch"),
            value -> ((ArrayNode) layouts(value).path("desktop")).remove(0),
            value -> placement(value, "desktop", "map").put("widgetId", "foreign"),
            value -> placement(value, "desktop", "map").put("w", 1.5),
            value -> placement(value, "desktop", "map").remove("x"),
            value -> value.remove("layouts")
        )) {
            var candidate = dashboard(basePanels);
            corrupt.accept(candidate);
            assertThat(checks(verify(candidate, edits("map", WidgetField.ORDER)))).containsOnly(
                VerificationCheck.LAYOUT_STRUCTURE
            );
        }
        var duplicate = dashboard(basePanels);
        widget(duplicate, "speed").put("id", "map");
        assertThat(checks(verify(duplicate, edits("map", WidgetField.ORDER)))).contains(
            VerificationCheck.WIDGET_IDENTITY
        );
    }

    @Test
    void dashboardRootIsPreservedExceptExplicitFields() {
        var renamed = base.deepCopy().put("name", "Tram");
        var name = new ExpectedOutcome.DashboardValue(
            DashboardField.NAME,
            TextNode.valueOf("Tram")
        );
        var mask = new DashboardChangeMask(Set.of(DashboardField.NAME), Map.of());
        assertThat(verify(renamed, mask, name).status()).isEqualTo(VerificationStatus.APPLIED);

        var described = renamed.deepCopy().put("description", "Added by the writer");
        assertThat(verify(described, mask, name).failures()).containsExactly(
            VerificationFailure.dashboard(
                VerificationCheck.DASHBOARD_FIELD_PRESERVED,
                List.of("description")
            )
        );
        assertThat(checks(verify(base.deepCopy().put("name", "Bus"), mask, name))).containsExactly(
            VerificationCheck.DASHBOARD_VALUE
        );
    }

    @Test
    void deviceScopeGrowsOnlyByShownDevicesAndNeverDropsOne() {
        var mask = new DashboardChangeMask(
            Set.of(DashboardField.DEVICES),
            Map.of("speed", changes(WidgetField.DEVICES))
        );
        var outcome = new ExpectedOutcome.WidgetValue(
            "speed",
            WidgetField.DEVICES,
            JSON.valueToTree(List.of("tram-2"))
        );
        var panels = List.of(map, with(speed, "deviceIds", List.of("tram-2")), doors, chart);
        assertThat(
            verify(dashboard(List.of("tram-1", "tram-2"), panels), mask, outcome).status()
        ).isEqualTo(VerificationStatus.APPLIED);
        assertThat(
            checks(verify(dashboard(List.of("tram-2"), panels), mask, outcome))
        ).containsExactly(VerificationCheck.DASHBOARD_FIELD_PRESERVED);
        assertThat(
            checks(verify(dashboard(List.of("tram-1", "tram-2", "tram-3"), panels), mask, outcome))
        ).containsExactly(VerificationCheck.DASHBOARD_FIELD_PRESERVED);
    }

    @Test
    void deviceReplacementMustReachTheBindingAndEveryQuerySeries() {
        var mask = new DashboardChangeMask(
            Set.of(DashboardField.DEVICES),
            Map.of("chart", changes(WidgetField.DEVICES, WidgetField.METRIC))
        );
        var outcome = new ExpectedOutcome.WidgetValue(
            "chart",
            WidgetField.DEVICES,
            JSON.valueToTree(List.of("tram-2"))
        );
        var devices = List.of("tram-1", "tram-2");
        var candidate = dashboard(
            devices,
            List.of(map, speed, doors, with(chart, "deviceIds", List.of("tram-2")))
        );
        assertThat(verify(candidate, mask, outcome).status()).isEqualTo(VerificationStatus.APPLIED);

        ((ObjectNode) widget(candidate, "chart").at("/query/series/0")).put("deviceId", "tram-1");
        assertThat(checks(verify(candidate, mask, outcome))).containsExactly(
            VerificationCheck.WIDGET_BINDING_CONSISTENT
        );

        var untouched = dashboard(devices, basePanels);
        // The scope gained a device that never reached the widget.
        assertThat(checks(verify(untouched, mask, outcome))).containsExactly(
            VerificationCheck.WIDGET_VALUE,
            VerificationCheck.DASHBOARD_FIELD_PRESERVED
        );
    }

    @Test
    void globalPeriodReachesInheritingWidgetsButNotAnExplicitOverride() {
        var own = with(chart, "period", "LAST_7_DAYS");
        var before = prepared(dashboard(List.of(map, speed, doors, own)), "base-digest");
        var mask = new DashboardChangeMask(Set.of(DashboardField.PERIOD), Map.of());
        var outcome = new ExpectedOutcome.DashboardValue(
            DashboardField.PERIOD,
            TextNode.valueOf("LAST_6_HOURS")
        );
        var candidate = ComposedDashboard.definition(
            "Line",
            "LAST_6_HOURS",
            List.of("tram-1"),
            List.of(map, speed, doors, own)
        );
        assertThat(
            DashboardOutcomeVerifier.verify(
                input(before, candidate, mask, List.of(PENDING), outcome)
            ).status()
        ).isEqualTo(VerificationStatus.APPLIED);

        var overwritten = ComposedDashboard.definition(
            "Line",
            "LAST_6_HOURS",
            List.of("tram-1"),
            List.of(map, speed, doors, chart)
        );
        var report = DashboardOutcomeVerifier.verify(
            input(before, overwritten, mask, List.of(PENDING), outcome)
        );
        assertThat(checks(report)).containsExactly(VerificationCheck.WIDGET_FIELD_PRESERVED);
        assertThat(report.failures().getFirst().widgetId()).isEqualTo("chart");
    }

    @Test
    void alreadySatisfiedNeedsProofWhileAnEmptyEditIsRejected() {
        var hidden = new ExpectedOutcome.WidgetSetting(
            "map",
            "showTitle",
            JSON.getNodeFactory().booleanNode(false)
        );
        var satisfied = verify(base, mask(Map.of()), hidden);
        assertThat(satisfied.status()).isEqualTo(VerificationStatus.ALREADY_SATISFIED);
        assertThat(satisfied.acceptsNewReview()).isFalse();
        assertThat(satisfied.differences()).isEmpty();

        assertThat(
            checks(
                verify(
                    base,
                    edits("speed", WidgetField.ORDER),
                    new ExpectedOutcome.WidgetOrder(List.of("speed", "map"))
                )
            )
        ).containsOnly(VerificationCheck.WIDGET_ORDER, VerificationCheck.EFFECT_PRESENT);
        assertThat(checks(verify(base, mask(Map.of())))).containsExactly(
            VerificationCheck.GOAL_COVERED,
            VerificationCheck.EFFECT_PRESENT
        );
    }

    @Test
    void absentSettingDiffersFromAnExplicitNull() {
        var candidate = dashboard(basePanels);
        ((ObjectNode) widget(candidate, "speed").path("presentation")).putNull("compact");
        var mask = mask(Map.of("speed", WidgetChanges.edited(Set.of(), Set.of("compact"))));
        assertThat(
            checks(
                verify(
                    candidate,
                    mask,
                    new ExpectedOutcome.WidgetSetting("speed", "compact", MissingNode.getInstance())
                )
            )
        ).containsExactly(VerificationCheck.WIDGET_SETTING);
    }

    @Test
    void keyOrderAndNumberRepresentationAreNotChanges() throws Exception {
        var reordered = JSON.createObjectNode();
        var names = new ArrayList<String>();
        base.fieldNames().forEachRemaining(names::add);
        for (String name : names.reversed()) {
            reordered.set(name, base.get(name).deepCopy());
        }
        placement(reordered, "desktop", "map").put("h", 8L);
        assertThat(
            verify(reordered, mask(Map.of()), value("map", WidgetField.TITLE, "map title")).status()
        ).isEqualTo(VerificationStatus.ALREADY_SATISFIED);
    }

    @Test
    void retainedGoalsCannotDisappearAndOnlyAUserMessageReleasesThem() {
        var candidate = dashboard(List.of(with(map, "title", "Route"), speed, doors, chart));
        var mask = edits("map", WidgetField.TITLE);
        var outcome = value("map", WidgetField.TITLE, "Route");
        var baseline = prepared(base, "base-digest");
        record Case(AssistantProtocol.Goal goal, List<GoalDeferral> deferrals, Object expected) {}
        for (var item : List.of(
            new Case(
                goal("move", MESSAGE, GoalDisposition.PENDING, null),
                List.of(),
                VerificationCheck.GOAL_COVERED
            ),
            new Case(
                goal("move", MESSAGE, GoalDisposition.SUPERSEDED, null),
                List.of(),
                VerificationCheck.GOAL_COVERED
            ),
            new Case(
                goal("move", MESSAGE, GoalDisposition.PENDING, null),
                List.of(new GoalDeferral("move", "writer-output")),
                VerificationCheck.GOAL_COVERED
            ),
            new Case(
                goal("move", "writer-output", GoalDisposition.VERIFIED, null),
                List.of(),
                VerificationCheck.GOAL_GROUNDED
            ),
            new Case(goal("move", MESSAGE, GoalDisposition.VERIFIED, null), List.of(), "OK"),
            new Case(goal("move", MESSAGE, GoalDisposition.SUPERSEDED, MESSAGE), List.of(), "OK"),
            new Case(
                goal("move", MESSAGE, GoalDisposition.PENDING, null),
                List.of(new GoalDeferral("move", MESSAGE)),
                "OK"
            )
        )) {
            var report = DashboardOutcomeVerifier.verify(
                new VerificationInput(
                    baseline,
                    prepared(candidate, "candidate-digest"),
                    mask,
                    List.of(PENDING, item.goal()),
                    List.of(new GoalOutcome(Set.of(GOAL), outcome)),
                    item.deferrals(),
                    Set.of(MESSAGE)
                )
            );
            if (item.expected() instanceof VerificationCheck check) {
                assertThat(report.failures()).containsExactly(
                    VerificationFailure.goal(check, "move")
                );
            } else {
                assertThat(report.status()).isEqualTo(VerificationStatus.APPLIED);
            }
        }
    }

    @Test
    void outcomeCannotServeAnUnknownGoal() {
        var report = DashboardOutcomeVerifier.verify(
            new VerificationInput(
                prepared(base, "base-digest"),
                prepared(base, "candidate-digest"),
                mask(Map.of()),
                List.of(),
                List.of(
                    new GoalOutcome(
                        Set.of("invented"),
                        value("map", WidgetField.TITLE, "map title")
                    )
                ),
                List.of(),
                Set.of(MESSAGE)
            )
        );
        assertThat(checks(report)).contains(VerificationCheck.OUTCOME_GOAL_LIVE);
    }

    @Test
    void compoundEditIsRejectedAsAWholeWhenOneOutcomeIsMissing() {
        var report = verify(
            dashboard(List.of(with(map, "title", "Route"), speed, doors, chart)),
            mask(Map.of("map", changes(WidgetField.TITLE), "chart", changes(WidgetField.HEIGHT))),
            value("map", WidgetField.TITLE, "Route"),
            new ExpectedOutcome.WidgetHeight("chart", 7)
        );
        assertThat(report.status()).isEqualTo(VerificationStatus.REJECTED);
        assertThat(checks(report)).containsOnly(VerificationCheck.WIDGET_SIZE);
    }

    @Test
    void listedDetailsAreBoundedWithoutHidingTheTotalOrTheVerdict() {
        var candidate = dashboard(basePanels);
        var payload = (ObjectNode) widget(candidate, "map").path("payload");
        int changes = VerificationReport.MAX_LISTED_DIFFERENCES + 1;
        for (int index = 0; index < changes; index++) {
            payload.put("extra" + index, index);
        }
        var report = verify(
            candidate,
            mask(Map.of()),
            value("map", WidgetField.TITLE, "map title")
        );
        assertThat(report.status()).isEqualTo(VerificationStatus.REJECTED);
        assertThat(report.failures()).hasSize(VerificationReport.MAX_LISTED_FAILURES);
        assertThat(report.failureCount()).isEqualTo(changes);
        assertThat(report.differences()).hasSize(VerificationReport.MAX_LISTED_DIFFERENCES);
        assertThat(report.differenceCount()).isEqualTo(changes);
    }

    @Test
    void contractRejectsAmbiguousInputs() {
        for (Runnable invalid : List.<Runnable>of(
            () -> WidgetChanges.edited(Set.of(), Set.of()),
            () -> new WidgetChanges(WidgetChanges.Kind.REMOVE, Set.of(WidgetField.TITLE), Set.of()),
            () -> value("map", WidgetField.WIDTH, "FULL"),
            () -> new ExpectedOutcome.WidgetHeight("map", 13),
            () -> new ExpectedOutcome.WidgetOrder(List.of("map", "map")),
            () -> new ExpectedOutcome.WidgetRemoved(" "),
            () -> new GoalOutcome(Set.of(), new ExpectedOutcome.WidgetPresent("map")),
            () -> prepared(base, " "),
            () -> prepared(MissingNode.getInstance(), "digest")
        )) {
            assertThatThrownBy(invalid::run).isInstanceOf(IllegalArgumentException.class);
        }
    }

    /** A gap in the owner's grid is not a reason to refuse another name. */
    @Test
    void rootEditAcceptsAnOwnerLayoutThatACompositionCouldNotHave() {
        var owned = base.deepCopy();
        ((ObjectNode) owned.at("/layouts/desktop/0")).put("y", 7);
        var renamed = owned.deepCopy().put("name", "Depot");
        var report = rootEdit(owned, renamed, List.of(PENDING), name("Depot"));
        assertThat(report.failures()).isEmpty();
        assertThat(report.status()).isEqualTo(VerificationStatus.APPLIED);
        assertThat(report.differences()).hasSize(1);
        assertThat(
            rootEdit(owned, owned.deepCopy(), List.of(PENDING), name("Line")).status()
        ).isEqualTo(VerificationStatus.ALREADY_SATISFIED);
    }

    @Test
    void rootEditCannotHideAnotherChangeOrDropAGoal() {
        var renamed = base.deepCopy().put("name", "Depot");
        var widget = renamed.deepCopy();
        ((ObjectNode) widget.at("/widgets/0")).put("title", "Hidden");
        assertThat(checks(rootEdit(base, widget, List.of(PENDING), name("Depot")))).containsExactly(
            VerificationCheck.WIDGET_FIELD_PRESERVED
        );

        var layout = renamed.deepCopy();
        ((ObjectNode) layout.at("/layouts/desktop/0")).put("y", 7);
        assertThat(checks(rootEdit(base, layout, List.of(PENDING), name("Depot")))).containsExactly(
            VerificationCheck.LAYOUT_PRESERVED
        );

        assertThat(rootEdit(base, renamed, List.of(PENDING), name("Other")).status()).isEqualTo(
            VerificationStatus.REJECTED
        );

        var second = goal("goal-2", PENDING.sourceMessageId(), GoalDisposition.PENDING, null);
        assertThat(
            checks(rootEdit(base, renamed, List.of(PENDING, second), name("Depot")))
        ).containsExactly(VerificationCheck.GOAL_COVERED);
    }

    private static VerificationReport rootEdit(
        ObjectNode owned,
        ObjectNode candidate,
        List<AssistantProtocol.Goal> goals,
        ExpectedOutcome outcome
    ) {
        return DashboardOutcomeVerifier.verifyRootEdit(
            input(
                prepared(owned, "base-digest"),
                candidate,
                new DashboardChangeMask(Set.of(DashboardField.NAME), Map.of()),
                goals,
                outcome
            )
        );
    }

    private static ExpectedOutcome name(String expected) {
        return new ExpectedOutcome.DashboardValue(DashboardField.NAME, TextNode.valueOf(expected));
    }

    private VerificationReport verify(
        ObjectNode candidate,
        DashboardChangeMask mask,
        ExpectedOutcome... outcomes
    ) {
        return DashboardOutcomeVerifier.verify(
            input(prepared(base, "base-digest"), candidate, mask, List.of(PENDING), outcomes)
        );
    }

    private static VerificationInput input(
        PreparedDefinition base,
        ObjectNode candidate,
        DashboardChangeMask mask,
        List<AssistantProtocol.Goal> goals,
        ExpectedOutcome... outcomes
    ) {
        return new VerificationInput(
            base,
            prepared(candidate, "candidate-digest"),
            mask,
            goals,
            Arrays.stream(outcomes)
                .map(outcome -> new GoalOutcome(Set.of(GOAL), outcome))
                .toList(),
            List.of(),
            Set.of(MESSAGE)
        );
    }

    private static PreparedDefinition prepared(JsonNode definition, String digest) {
        return new PreparedDefinition(definition, digest);
    }

    private static AssistantProtocol.Goal goal(
        String id,
        String source,
        GoalDisposition disposition,
        String supersededBy
    ) {
        return new AssistantProtocol.Goal(id, source, "text", disposition, supersededBy);
    }

    private static List<VerificationCheck> checks(VerificationReport report) {
        return report.failures().stream().map(VerificationFailure::check).toList();
    }

    private static ExpectedOutcome value(String id, WidgetField field, String expected) {
        return new ExpectedOutcome.WidgetValue(id, field, TextNode.valueOf(expected));
    }

    private static DashboardChangeMask mask(Map<String, WidgetChanges> widgets) {
        return new DashboardChangeMask(Set.of(), widgets);
    }

    private static DashboardChangeMask edits(String id, WidgetField... fields) {
        return mask(Map.of(id, changes(fields)));
    }

    private static WidgetChanges changes(WidgetField... fields) {
        return WidgetChanges.edited(Set.of(fields), Set.of());
    }

    private static ObjectNode dashboard(List<Map<String, Object>> panels) {
        return dashboard(List.of("tram-1"), panels);
    }

    /** Widgets keep the first device explicitly, as the compiler does when the scope grows. */
    private static ObjectNode dashboard(List<String> devices, List<Map<String, Object>> panels) {
        return ComposedDashboard.definition("Line", "LAST_1_HOUR", devices, panels);
    }

    private static Map<String, Object> panel(
        String key,
        String type,
        String width,
        int height,
        String... fields
    ) {
        var panel = new LinkedHashMap<String, Object>();
        panel.put("key", key);
        panel.put("type", type);
        panel.put("title", key + " title");
        panel.put("deviceIds", List.of("tram-1"));
        panel.put("width", width);
        panel.put("height", height);
        for (int index = 0; index < fields.length; index += 2) {
            panel.put(fields[index], fields[index + 1]);
        }
        return panel;
    }

    private static Map<String, Object> with(Map<String, Object> panel, String field, Object value) {
        var changed = new LinkedHashMap<>(panel);
        changed.put(field, value);
        return changed;
    }

    private static ObjectNode widget(ObjectNode definition, String id) {
        for (var widget : definition.path("widgets")) {
            if (widget.path("id").asText().equals(id)) {
                return (ObjectNode) widget;
            }
        }
        throw new AssertionError(id);
    }

    private static ObjectNode query(ObjectNode widget) {
        return (ObjectNode) widget.path("query");
    }

    private static ObjectNode layouts(ObjectNode definition) {
        return (ObjectNode) definition.path("layouts");
    }

    private static ObjectNode placement(ObjectNode definition, String breakpoint, String id) {
        for (var item : layouts(definition).path(breakpoint)) {
            if (item.path("widgetId").asText().equals(id)) {
                return (ObjectNode) item;
            }
        }
        throw new AssertionError(id);
    }
}
