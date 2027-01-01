package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.DashboardEditScope;
import com.voltcanary.aiagent.service.ExplicitDashboardLookup;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.RefinementChangeKind;
import com.voltcanary.aiagent.orchestration.contract.RefinementOutcomeType;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.service.DashboardLookupFixture;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A dashboard named by its ID was made elsewhere, so the conversation holds no review of it. */
class DashboardByIdScenarioTest {

    private static final String CREATE_STEP = "create";
    private static final String EDIT_STEP = "edit";
    private static final String GOAL = "goal";
    private static final String OLD_NAME = "Night shift";
    private static final String NEW_NAME = "Workshop";
    private static final String LATER_NAME = "Garage";

    private final UUID dashboard = UUID.randomUUID();
    private PrimaryRuntimeFixture f;

    @BeforeEach
    void start() throws Exception {
        f = new PrimaryRuntimeFixture();
    }

    @AfterEach
    void stop() {
        f.close();
    }

    @Test
    void renameByIdChangesOnlyTheNameOfTheOwnersDefinition() {
        ownerDashboard();
        var before = f.draft().path("definition");
        var prepared = prepareRename();
        var outcome = prepared.step(EDIT_STEP).refinementOutcome();
        assertEquals(RefinementOutcomeType.APPLIED, outcome.type());
        assertNull(outcome.baseReviewId(), "no review of ours describes this dashboard");
        assertEquals(1, outcome.changes().size());
        var change = outcome.changes().getFirst();
        assertEquals(RefinementChangeKind.DASHBOARD_RENAMED, change.kind());
        assertEquals(OLD_NAME, change.before());
        assertEquals(NEW_NAME, change.after());
        var renamed = f.confirm(prepared, EDIT_STEP);

        assertEquals(PlanStatus.SUCCEEDED, renamed.status());
        assertEquals(dashboard.toString(), f.dashboardId());
        var expected = before.<ObjectNode>deepCopy().put("name", NEW_NAME);
        assertEquals(expected, f.draft().path("definition"));
        f.assertScriptConsumed();
    }

    @Test
    void renamingToTheCurrentNameIsReportedAsAlreadySatisfied() {
        ownerDashboard();
        var before = f.draft().path("definition");
        f.script(this::boundEdit);
        f.script(step -> f.rename(DashboardSkillContract.UPDATE, OLD_NAME));
        var prepared = f.send(null, renameMessage());

        assertEquals(PlanStatus.WAITING_CONFIRMATION, prepared.status(), () ->
            f.describe(prepared)
        );
        var outcome = prepared.step(EDIT_STEP).refinementOutcome();
        assertEquals(RefinementOutcomeType.ALREADY_SATISFIED, outcome.type());
        assertTrue(outcome.changes().isEmpty());
        assertEquals(before, f.draft().path("definition"));
        f.assertScriptConsumed();
    }

    @Test
    void aStepThatDoesNotBindTheNamedDashboardIsCorrectedOnce() {
        ownerDashboard();
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, EDIT_STEP, DashboardSkillContract.UPDATE, GOAL)
        );
        f.script(planner -> {
            assertTrue(f.lastRequest().contains("REQUESTED_DASHBOARD_NOT_BOUND"));
            return boundEdit(planner);
        });
        f.script(step -> f.rename(DashboardSkillContract.UPDATE, NEW_NAME));
        var prepared = f.send(null, renameMessage());
        assertEquals(PlanStatus.WAITING_CONFIRMATION, prepared.status(), () ->
            f.describe(prepared)
        );
        f.assertScriptConsumed();
    }

    @Test
    void theNamedDashboardWinsOverTheOneSavedInThisConversation() {
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, CREATE_STEP, DashboardSkillContract.CREATE, GOAL)
        );
        f.script(step -> f.needContext());
        f.script(step -> f.create("Overview"));
        f.confirm(f.send(null, "Create a dashboard with a note"), CREATE_STEP);
        assertNotEquals(dashboard.toString(), f.dashboardId());

        ownerDashboard();
        assertEquals(PlanStatus.SUCCEEDED, f.confirm(prepareRename(), EDIT_STEP).status());
        assertEquals(dashboard.toString(), f.dashboardId());
        assertEquals(NEW_NAME, f.draft().at("/definition/name").asText());
        f.assertScriptConsumed();
    }

    @Test
    void theNextRenameContinuesWithoutRepeatingTheId() {
        ownerDashboard();
        f.confirm(prepareRename(), EDIT_STEP);
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, EDIT_STEP, DashboardSkillContract.UPDATE, GOAL)
        );
        f.script(step -> {
            assertEquals(
                NEW_NAME,
                step.findValue("currentDashboardName").asText(),
                "the owner's saved name is the new base"
            );
            return f.rename(DashboardSkillContract.UPDATE, LATER_NAME);
        });
        var again = f.send(null, "Rename it to Garage");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, again.status(), () -> f.describe(again));
        assertEquals(PlanStatus.SUCCEEDED, f.confirm(again, EDIT_STEP).status());
        assertEquals(dashboard.toString(), f.dashboardId());
        assertEquals(LATER_NAME, f.draft().at("/definition/name").asText());
        f.assertScriptConsumed();
    }

    private IntentPlans.State prepareRename() {
        f.script(this::boundEdit);
        f.script(step -> {
            assertEquals(
                DashboardEditScope.NAME_ONLY.name(),
                step.findValue(DashboardEditScope.CONTEXT_FIELD).asText()
            );
            assertEquals(OLD_NAME, step.findValue("currentDashboardName").asText());
            return f.rename(DashboardSkillContract.UPDATE, NEW_NAME);
        });
        var prepared = f.send(null, renameMessage());
        assertEquals(PlanStatus.WAITING_CONFIRMATION, prepared.status(), () ->
            f.describe(prepared)
        );
        return prepared;
    }

    private JsonNode boundEdit(JsonNode planner) {
        var proposal = f.plan(
            PlannerDecision.PLAN,
            EDIT_STEP,
            DashboardSkillContract.UPDATE,
            GOAL
        );
        proposal
            .withArray("/steps/0/inputs")
            .addObject()
            .put("field", ExplicitDashboardLookup.TARGET_FIELD)
            .putObject("binding")
            .put("kind", "resource_refs")
            .putArray("refs")
            .add(namedChoice(planner).path("ref").asText());
        return proposal;
    }

    private JsonNode namedChoice(JsonNode planner) {
        for (var choice : planner.path("resourceChoices"))
            if (
                choice
                    .path("properties")
                    .path(ExplicitDashboardLookup.TARGET_FIELD)
                    .asText()
                    .equals(dashboard.toString())
            ) return choice;
        throw new AssertionError("The named dashboard is not offered: " + planner);
    }

    private String renameMessage() {
        return "Rename the dashboard " + dashboard + " to Workshop";
    }

    /** Fields the assistant does not model must survive the rename. */
    private void ownerDashboard() {
        var definition = f.support.mapper.createObjectNode().put("name", OLD_NAME);
        definition.putObject("defaultContext").putObject("time").put("preset", "LAST_7_DAYS");
        definition.putArray("widgets").addObject().put("id", "w1").put("type", "text-note");
        definition.putObject("layouts").putArray("desktop");
        definition.putObject("ownerOnlySettings").put("theme", "dark");
        f.saveDraft(dashboard.toString(), definition);
        DashboardLookupFixture.answer(
            f.support.contexts,
            new ExplicitDashboardLookup(
                dashboard,
                ExplicitDashboardLookup.Outcome.AVAILABLE,
                OLD_NAME
            )
        );
    }
}
