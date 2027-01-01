package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.voltcanary.aiagent.adapter.PlannerBindingScope;
import com.voltcanary.aiagent.adapter.PrimaryPlannerProjection;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.FactConfirmation;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.ParameterOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.GraphRejection;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.service.PrimaryPlannerChecks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Correction feedback must name exact IDs and reject exactly what canonical graph admission rejects. */
class PlannerGraphFeedbackTest {

    private static final String DEVICE = "CREATE_DEVICE";
    private static final String SOURCE = "CONNECT_SOURCE";
    private static final String DASHBOARD = "CREATE_DASHBOARD";
    private static final String MESSAGE = UUID.randomUUID().toString();

    private IntentScenarioSupport f;

    @BeforeEach
    void start() throws Exception {
        f = new IntentScenarioSupport();
    }

    @Test
    void dependencyOnAReplacedBranchNamesTheInvalidatedSteps() {
        var state = state(
            List.of(
                step("device", DEVICE, StepStatus.SUCCEEDED, List.of(), "g-device"),
                step(
                    "source",
                    SOURCE,
                    StepStatus.WAITING_CONFIRMATION,
                    List.of("device"),
                    "g-source"
                ),
                step("board", DASHBOARD, StepStatus.BLOCKED, List.of("source"), "g-board")
            ),
            List.of()
        );
        String diagnostic = rejected(
            state,
            amend(
                List.of("source"),
                proposed("source2", SOURCE, List.of("device"), "g-source"),
                proposed("board2", DASHBOARD, List.of("board"), "g-board")
            ),
            GraphRejection.DEPENDENCY_UNAVAILABLE
        );
        assertTrue(diagnostic.contains("Step board2 has unavailable dependencies [board]"));
        assertTrue(diagnostic.contains("itself replaces or invalidates [board]"));
        assertTrue(diagnostic.contains("step IDs are [device, source2]"));

        accepted(
            state,
            amend(
                List.of("source"),
                proposed("source2", SOURCE, List.of("device"), "g-source"),
                proposed("board2", DASHBOARD, List.of("source2"), "g-board")
            )
        );
    }

    @Test
    void cyclesNameTheirExactPathIncludingASelfDependency() {
        var state = state(List.of(), List.of());
        assertTrue(
            rejected(
                state,
                plan(proposed("a", DEVICE, List.of("a"), "g1")),
                GraphRejection.DEPENDENCY_CYCLE
            ).contains("a -> a")
        );
        assertTrue(
            rejected(
                state,
                plan(
                    proposed("a", DEVICE, List.of("c"), "g1"),
                    proposed("b", SOURCE, List.of("a"), "g2"),
                    proposed("c", DASHBOARD, List.of("b"), "g3")
                ),
                GraphRejection.DEPENDENCY_CYCLE
            ).contains("a -> c -> b -> a")
        );
        accepted(
            state,
            plan(
                proposed("a", DEVICE, List.of(), "g1"),
                proposed("b", SOURCE, List.of("a"), "g2"),
                proposed("c", DASHBOARD, List.of("a", "b"), "g3")
            )
        );
    }

    @Test
    void replacingAProducerOfExecutedWorkNamesTheProtectedDependent() {
        var state = state(
            List.of(
                step("device", DEVICE, StepStatus.FAILED, List.of(), "g-device"),
                step("source", SOURCE, StepStatus.UNKNOWN, List.of("device"), "g-source")
            ),
            List.of()
        );
        assertTrue(
            rejected(
                state,
                amend(
                    List.of("device"),
                    proposed("device2", DEVICE, List.of(), "g-device"),
                    proposed("source2", SOURCE, List.of("device2"), "g-source")
                ),
                GraphRejection.PERFORMED_DEPENDENT_IMMUTABLE
            ).contains("executed dependent steps [source]")
        );
    }

    @Test
    void droppedPendingGoalNamesTheGoalAndItsReplacedStep() {
        var state = state(
            List.of(step("board", DASHBOARD, StepStatus.FAILED, List.of(), "g-board")),
            List.of()
        );
        var proposal = amend(List.of("board"), proposed("board2", DASHBOARD, List.of(), "new"));
        var withGoal = new AssistantProtocol.PlannerResponse(
            proposal.version(),
            proposal.kind(),
            proposal.decision(),
            proposal.explanation(),
            null,
            proposal.supersedesStepIds(),
            null,
            proposal.steps(),
            List.of(new AssistantProtocol.GoalProposal("new", MESSAGE, "Change it")),
            List.of()
        );
        String diagnostic = rejected(state, withGoal, GraphRejection.UNCOVERED_RETAINED_GOAL);
        assertTrue(diagnostic.contains("Pending goalIds [g-board]"));
        assertTrue(diagnostic.contains("Replaced steps with pending goals are [board]"));
    }

    @Test
    void failedProducerStaysAdmissibleButIsNotSuggested() {
        var state = state(
            List.of(step("device", DEVICE, StepStatus.FAILED, List.of(), "g-device")),
            List.of()
        );
        accepted(
            state,
            amend(List.of(), proposed("source", SOURCE, List.of("device"), "g-device"))
        );
        String diagnostic = rejected(
            state,
            amend(List.of(), proposed("source", SOURCE, List.of("missing"), "g-device")),
            GraphRejection.DEPENDENCY_UNAVAILABLE
        );
        assertTrue(diagnostic.contains("step IDs are []"));
    }

    @Test
    void partlyExecutedStepStaysInHistoryForChecksGraphAndProviderSchema() {
        var receipt = UUID.randomUUID();
        var partial = new AssistantProtocol.StepState(
            "device",
            DEVICE,
            "1",
            AssistantProtocol.VERSION,
            1L,
            List.of(),
            List.of(),
            List.of("g-device"),
            StepStatus.FAILED,
            receipt.toString(),
            receipt.toString(),
            null
        );
        var replacement = amend(
            List.of("device"),
            proposed("device2", DEVICE, List.of(), "g-device")
        );
        accepted(state(List.of(partial), List.of()), replacement);
        var fact = fact(receipt);
        rejected(
            state(List.of(partial), List.of(fact)),
            replacement,
            GraphRejection.PERFORMED_STEP_IMMUTABLE
        );

        var request = f.mapper.createObjectNode().put("messageId", MESSAGE);
        request.putArray("catalogue");
        request.set(
            "planSummary",
            f.mapper.valueToTree(
                new AssistantProtocol.PlanSummary(
                    UUID.randomUUID().toString(),
                    1L,
                    List.of(
                        new AssistantProtocol.PlanSummaryStepsItem(
                            "device",
                            DEVICE,
                            StepStatus.FAILED,
                            receipt.toString(),
                            List.of(),
                            List.of("g-device")
                        )
                    ),
                    List.of()
                )
            )
        );
        request.putArray("facts");
        assertEquals("device", supersedable(request));
        request.putArray("facts").add(f.mapper.valueToTree(fact.fact()));
        assertEquals("", supersedable(request));
    }

    @Test
    void outputBindingFeedbackOffersOnlyCompatibleOutputsOfThatStep() {
        var scope = new PlannerBindingScope(
            Map.of(
                DASHBOARD,
                Map.of("deviceId", "device-id"),
                SOURCE,
                Map.of("deviceId", "device-id")
            ),
            Map.of(),
            Map.of(
                DEVICE,
                Map.of("deviceId", "device-id"),
                SOURCE,
                Map.of("dataSourceId", "source-id")
            ),
            Map.of("device", DEVICE)
        );
        var valid = output("device", "deviceId");
        assertDoesNotThrow(() -> scope.validate(valid));
        var unknown = assertThrows(ModelProposalRejected.class, () ->
            scope.validate(output("device", "id"))
        );
        assertTrue(unknown.diagnostic().startsWith(GraphRejection.UNKNOWN_OUTPUT_KEY.name()));
        assertTrue(unknown.diagnostic().contains("outputKeys of that step are [deviceId]"));
        var proposal = output("source", "dataSourceId");
        ((ArrayNode) proposal.path("steps"))
            .addObject()
            .put("stepId", "source")
            .put("intentId", SOURCE);
        var mismatch = assertThrows(ModelProposalRejected.class, () -> scope.validate(proposal));
        assertTrue(mismatch.diagnostic().startsWith("OUTPUT_BINDING_TYPE_MISMATCH"));
        assertTrue(mismatch.diagnostic().contains("declares dataSourceId as source-id"));
        // An unknown producer is left to the dependency check.
        assertDoesNotThrow(() -> scope.validate(output("missing", "deviceId")));
    }

    private JsonNode output(String producer, String key) {
        var proposal = f.mapper.createObjectNode();
        var step = proposal
            .putArray("steps")
            .addObject()
            .put("stepId", "board")
            .put("intentId", DASHBOARD);
        step.putArray("inputs")
            .addObject()
            .put("field", "deviceId")
            .putObject("binding")
            .put("kind", BindingKind.STEP_OUTPUT.wireValue())
            .put("stepId", producer)
            .put("outputKey", key);
        return proposal;
    }

    private String supersedable(JsonNode request) {
        var projection = new PrimaryPlannerProjection(
            f.mapper,
            request,
            f.validator.projection("plannerResponse")
        );
        var ids = new ArrayList<String>();
        projection
            .request()
            .path("supersedableStepIds")
            .forEach(id -> ids.add(id.asText()));
        return String.join(",", ids);
    }

    private String rejected(
        IntentPlans.State state,
        AssistantProtocol.PlannerResponse proposal,
        GraphRejection reason
    ) {
        var feedback = assertThrows(ModelProposalRejected.class, () -> check(state, proposal));
        var graph = assertThrows(IntentPlans.Rejected.class, () -> admit(state, proposal));
        assertTrue(feedback.diagnostic().startsWith(reason.name()), feedback.diagnostic());
        assertEquals(reason.name(), graph.getMessage());
        return feedback.diagnostic();
    }

    private void accepted(IntentPlans.State state, AssistantProtocol.PlannerResponse proposal) {
        assertDoesNotThrow(() -> check(state, proposal));
        assertFalse(admit(state, proposal).steps().isEmpty());
    }

    private void check(IntentPlans.State state, AssistantProtocol.PlannerResponse proposal) {
        PrimaryPlannerChecks.validate(
            new IntentPlans.ModelInput(null, state, Map.of(), null),
            f.mapper.valueToTree(proposal)
        );
    }

    private IntentPlans.State admit(
        IntentPlans.State state,
        AssistantProtocol.PlannerResponse proposal
    ) {
        return f.graph.apply(
            state,
            proposal,
            Set.of(MESSAGE),
            MESSAGE,
            true,
            f.skills.authorized(),
            f.skills.capabilities()
        );
    }

    private AssistantProtocol.PlannerResponse plan(AssistantProtocol.StepProposal... steps) {
        var goals = Arrays.stream(steps)
            .map(step ->
                new AssistantProtocol.GoalProposal(step.goalIds().getFirst(), MESSAGE, "Do it")
            )
            .toList();
        return response(PlannerDecision.PLAN, List.of(), goals, steps);
    }

    private AssistantProtocol.PlannerResponse amend(
        List<String> replaced,
        AssistantProtocol.StepProposal... steps
    ) {
        return response(PlannerDecision.AMEND, replaced, List.of(), steps);
    }

    private AssistantProtocol.PlannerResponse response(
        PlannerDecision decision,
        List<String> replaced,
        List<AssistantProtocol.GoalProposal> goals,
        AssistantProtocol.StepProposal... steps
    ) {
        return new AssistantProtocol.PlannerResponse(
            AssistantProtocol.VERSION,
            "planner.response",
            decision,
            "Change the plan",
            null,
            replaced,
            null,
            List.of(steps),
            goals,
            List.of()
        );
    }

    private AssistantProtocol.StepProposal proposed(
        String id,
        String intent,
        List<String> dependencies,
        String goal
    ) {
        return new AssistantProtocol.StepProposal(
            id,
            intent,
            dependencies,
            List.of(),
            List.of(goal)
        );
    }

    private AssistantProtocol.StepState step(
        String id,
        String intent,
        StepStatus status,
        List<String> dependencies,
        String goal
    ) {
        return new AssistantProtocol.StepState(
            id,
            intent,
            "1",
            AssistantProtocol.VERSION,
            1L,
            dependencies,
            List.of(),
            List.of(goal),
            status,
            null,
            null,
            null
        );
    }

    private IntentPlans.Confirmed fact(UUID receipt) {
        var action = UUID.randomUUID();
        return new IntentPlans.Confirmed(
            new AssistantProtocol.Fact(
                "created-device",
                "deviceId",
                f.mapper.valueToTree(UUID.randomUUID().toString()),
                ParameterOrigin.DOMAIN_RECEIPT,
                MESSAGE,
                receipt + ":" + action,
                FactConfirmation.CONFIRMED
            ),
            "device-id",
            new IntentPlans.Output(
                "deviceId",
                "device-id",
                receipt,
                action,
                "/deviceId",
                PlanningResourceKind.DEVICE
            )
        );
    }

    private IntentPlans.State state(
        List<AssistantProtocol.StepState> steps,
        List<IntentPlans.Confirmed> facts
    ) {
        var skills = new LinkedHashMap<String, IntentPlans.Skill>();
        var goals = new ArrayList<AssistantProtocol.Goal>();
        for (var step : steps) {
            var manifest = f.registry.manifest(
                step.intentId(),
                f.skills.authorized(),
                f.skills.capabilities()
            );
            skills.put(
                step.stepId(),
                new IntentPlans.Skill(
                    manifest.skillId(),
                    manifest.skillVersion(),
                    manifest.instructions().digest()
                )
            );
            goals.add(
                new AssistantProtocol.Goal(
                    step.goalIds().getFirst(),
                    MESSAGE,
                    "Requested work",
                    GoalDisposition.PENDING,
                    null
                )
            );
        }
        return new IntentPlans.State(
            UUID.randomUUID(),
            f.conversation,
            1L,
            PlanStatus.ACTIVE,
            steps,
            goals,
            facts,
            null,
            new AssistantProtocol.Focus(null, null, null, null, FocusOrigin.NONE),
            skills,
            Map.of(),
            Map.of(),
            "policy",
            "1",
            f.now.plusSeconds(60),
            List.of()
        );
    }
}
