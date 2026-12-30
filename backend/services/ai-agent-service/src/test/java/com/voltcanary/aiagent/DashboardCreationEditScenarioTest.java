package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Create, confirm, save and edit through the composed runtime; only the provider and owner HTTP are local. */
class DashboardCreationEditScenarioTest {

    private static final String CREATE_STEP = "create";
    private static final String EDIT_STEP = "edit";
    private static final String CREATE_GOAL = "create-goal";
    private static final String EDIT_GOAL = "edit-goal";
    private static final String CREATED_NAME = "Overview";
    private static final String EDITED_NAME = "Workshop";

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
    void renameAfterSavedCreationStartsANewPlanOnTheSameDashboardAndKeepsItsReceipt() throws Exception {
        var created = createAndConfirm();
        var creationReview = created.reviews().get(CREATE_STEP);
        var receipt = f.receipt(creationReview);
        String dashboard = f.dashboardId();
        String widget = f.draft().at("/definition/widgets/0/id").asText();

        f.script(planner -> {
            assertTrue(planner.at("/planSummary/steps").isEmpty());
            assertTrue(planner.path("supersedableStepIds").isEmpty());
            // The new plan has no review of its own; the saved receipt supplies the subject.
            assertTrue(planner.at("/dialogue/focus/reviewId").isNull());
            assertEquals(
                creationReview.reviewId().toString(),
                planner.at("/resourceChoices/0/properties/reviewId").asText()
            );
            assertEquals(
                FocusOrigin.RECENT_RESULT.name(),
                planner.at("/activeSubject/origin").asText()
            );
            assertEquals(
                DashboardSkillContract.UPDATE,
                planner.at("/activeSubject/requiredIntent").asText()
            );
            var intents = planner.path("catalogue").findValuesAsText("intentId");
            assertFalse(intents.contains(DashboardSkillContract.REFINE));
            assertTrue(
                intents.containsAll(
                    List.of(
                        DashboardSkillContract.UPDATE,
                        DashboardSkillContract.CREATE,
                        AgentTool.READ_LATEST_TELEMETRY.name()
                    )
                )
            );
            return f.plan(
                PlannerDecision.PLAN,
                EDIT_STEP,
                DashboardSkillContract.UPDATE,
                EDIT_GOAL
            );
        });
        f.script(step -> f.rename(DashboardSkillContract.UPDATE, EDITED_NAME));
        // The console submits no parent review after a successful execution.
        var edited = f.send(null, "Rename it to Workshop");

        assertEquals(PlanStatus.WAITING_CONFIRMATION, edited.status(), () -> f.describe(edited));
        assertNotEquals(created.planId(), edited.planId());
        var saved = f.confirm(edited, EDIT_STEP);
        assertEquals(PlanStatus.SUCCEEDED, saved.status());
        assertEquals(dashboard, f.dashboardId());
        assertEquals(EDITED_NAME, f.draft().at("/definition/name").asText());
        assertEquals(widget, f.draft().at("/definition/widgets/0/id").asText());
        assertEquals(receipt, f.receipt(creationReview));
        assertEquals(
            StepStatus.SUCCEEDED,
            f.support.store
                .read(f.support.session.owner(), created.planId())
                .step(CREATE_STEP)
                .status()
        );
        assertEquals(1, f.support.mutations.get(AgentTool.CREATE_DASHBOARD).get());
        assertEquals(1, f.support.mutations.get(AgentTool.UPDATE_DASHBOARD_DRAFT).get());

        // The next edit continues from the latest update receipt, not from the creation.
        f.script(planner -> {
            assertEquals(
                edited.reviews().get(EDIT_STEP).reviewId().toString(),
                planner.at("/resourceChoices/0/properties/reviewId").asText()
            );
            return f.plan(
                PlannerDecision.PLAN,
                EDIT_STEP,
                DashboardSkillContract.UPDATE,
                EDIT_GOAL
            );
        });
        f.script(step -> f.rename(DashboardSkillContract.UPDATE, CREATED_NAME));
        assertEquals(
            PlanStatus.SUCCEEDED,
            f.confirm(f.send(null, "Use the first name again"), EDIT_STEP).status()
        );
        assertEquals(dashboard, f.dashboardId());
        assertEquals(CREATED_NAME, f.draft().at("/definition/name").asText());
        assertEquals(receipt, f.receipt(creationReview));
        f.assertScriptConsumed();
    }

    @Test
    void savedDashboardFactCannotBindADeviceAndOneCorrectionStatesTheExactTypes() throws Exception {
        createAndConfirm();
        f.script(planner -> {
            var fact = planner.at("/facts/0/factId").asText();
            assertEquals("dashboard-id", planner.path("factBindingTypes").path(fact).asText());
            assertEquals(
                "device-id",
                planner
                    .path("inputBindingTypes")
                    .path(DashboardSkillContract.CREATE)
                    .path("deviceId")
                    .asText()
            );
            var proposal = f.plan(
                PlannerDecision.PLAN,
                CREATE_STEP,
                DashboardSkillContract.CREATE,
                CREATE_GOAL
            );
            proposal
                .withArray("/steps/0/inputs")
                .addObject()
                .put("field", "deviceId")
                .putObject("binding")
                .put("kind", BindingKind.FACT_REF.wireValue())
                .put("factId", fact);
            return proposal;
        });
        f.script(planner -> {
            assertTrue(f.lastRequest().contains("FACT_BINDING_TYPE_MISMATCH"));
            assertTrue(f.lastRequest().contains("requires device-id"));
            assertTrue(f.lastRequest().contains("has type dashboard-id"));
            return f.plan(
                PlannerDecision.PLAN,
                CREATE_STEP,
                DashboardSkillContract.CREATE,
                CREATE_GOAL
            );
        });
        f.script(step -> f.needContext());
        f.script(step -> f.create(EDITED_NAME));
        var second = f.send(null, "Create another dashboard");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, second.status(), () -> f.describe(second));
        f.assertScriptConsumed();
    }

    @Test
    void draftChangedOutsideTheConversationBlocksOnlyItsOwnEdit() throws Exception {
        createAndConfirm();
        var changed = f.draft().withObject("/definition").put("name", "Changed elsewhere");
        f.saveDraft(f.dashboardId(), changed);

        f.script(planner -> {
            assertFalse(planner.has("activeSubject"));
            return f.plan(
                PlannerDecision.PLAN,
                CREATE_STEP,
                DashboardSkillContract.CREATE,
                CREATE_GOAL
            );
        });
        f.script(step -> f.needContext());
        f.script(step -> f.create(EDITED_NAME));
        var unrelated = f.send(null, "Create another dashboard");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, unrelated.status(), () ->
            f.describe(unrelated)
        );
        assertEquals("Changed elsewhere", f.draft().at("/definition/name").asText());
        f.assertScriptConsumed();
    }

    @Test
    void editOfADraftChangedElsewhereReportsTheConflictWithoutAnotherMutation() throws Exception {
        var created = createAndConfirm();
        var changed = f.draft().withObject("/definition").put("name", "Changed elsewhere");
        f.saveDraft(f.dashboardId(), changed);

        f.script(planner ->
            f.plan(PlannerDecision.PLAN, EDIT_STEP, DashboardSkillContract.UPDATE, EDIT_GOAL)
        );
        var conflict = assertThrows(IntentPlans.Rejected.class, () ->
            f.send(null, "Rename it to Workshop")
        );
        assertEquals("DASHBOARD_BASE_CHANGED_REVIEW_CURRENT_DRAFT", conflict.getMessage());
        assertEquals(HttpStatus.CONFLICT.value(), conflict.status());
        assertNull(f.support.mutations.get(AgentTool.UPDATE_DASHBOARD_DRAFT));

        // The rejected edit does not trap the conversation: a later turn can replace it.
        var open = f.planAfter(created);
        f.script(planner -> {
            assertEquals(EDIT_STEP, planner.at("/supersedableStepIds/0").asText());
            var proposal = f.plan(
                PlannerDecision.AMEND,
                CREATE_STEP,
                DashboardSkillContract.CREATE,
                CREATE_GOAL
            );
            proposal.withArray("/supersedesStepIds").add(EDIT_STEP);
            proposal.withArray("/supersedesGoalIds").add(EDIT_GOAL);
            return proposal;
        });
        f.script(step -> f.needContext());
        f.script(step -> f.create(EDITED_NAME));
        var next = f.send(open, "Leave it. Create another dashboard instead");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, next.status(), () -> f.describe(next));
        f.assertScriptConsumed();
    }

    private IntentPlans.State createAndConfirm() throws Exception {
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, CREATE_STEP, DashboardSkillContract.CREATE, CREATE_GOAL)
        );
        f.script(step -> f.needContext());
        f.script(step -> f.create(CREATED_NAME));
        var prepared = f.send(null, "Create a dashboard with a note");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, prepared.status(), () ->
            f.describe(prepared)
        );
        var created = f.confirm(prepared, CREATE_STEP);
        assertEquals(PlanStatus.SUCCEEDED, created.status());
        assertEquals(
            ReviewedPlanStatus.SUCCESS,
            f.receipt(created.reviews().get(CREATE_STEP)).status()
        );
        return created;
    }
}
