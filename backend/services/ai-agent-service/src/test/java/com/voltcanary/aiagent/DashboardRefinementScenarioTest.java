package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.outcome.VerificationCheck;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlannerDecision;
import com.voltcanary.aiagent.orchestration.contract.RefinementChangeKind;
import com.voltcanary.aiagent.orchestration.contract.RefinementOutcomeType;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.service.DashboardSkillContract;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verified edits through the composed runtime; the scripted model and the owner HTTP are local. */
class DashboardRefinementScenarioTest {

    private static final String CREATE_STEP = "create";
    private static final String EDIT_STEP = "edit";
    private static final String LATER_STEP = "later";
    private static final String CREATE_GOAL = "create-goal";
    private static final String NOTE_GOAL = "note-goal";
    private static final String EDIT_GOAL = "edit-goal";
    private static final String LATER_GOAL = "later-goal";
    private static final String NAME = "Overview";
    private static final String OTHER_NAME = "Workshop";
    private static final String NOTE_TITLE = "Shift notes";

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
    void appliedEditIsDescribedByItsVerifiedDifference() {
        var created = create();
        var edited = refine(created, f.rename(DashboardSkillContract.REFINE, OTHER_NAME));

        assertThat(edited.status())
            .as(f.describe(edited))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        var outcome = edited.step(EDIT_STEP).refinementOutcome();
        assertThat(outcome.type()).isEqualTo(RefinementOutcomeType.APPLIED);
        assertThat(outcome.baseReviewId()).isEqualTo(reviewId(created, CREATE_STEP));
        assertThat(outcome.changes()).containsExactly(
            new AssistantProtocol.RefinementChange(
                RefinementChangeKind.DASHBOARD_RENAMED,
                null,
                null,
                NAME,
                OTHER_NAME
            )
        );
        assertThat(outcome.settledGoalIds()).containsExactly(CREATE_GOAL, EDIT_GOAL);
        assertThat(f.lastReply())
            .contains(NAME, OTHER_NAME)
            // The scripted model prose is present only behind the comment label.
            .endsWith(": Prepare the requested change");
        assertThat(f.savedReviews()).isEqualTo(2);
        f.assertScriptConsumed();
    }

    @Test
    void satisfiedRequestKeepsTheSameReviewAndItCreatesTheExactReviewedDraft() {
        var created = create();
        var before = stored(created, CREATE_STEP);
        var edited = refine(created, f.rename(DashboardSkillContract.REFINE, NAME));

        assertThat(edited.status())
            .as(f.describe(edited))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        assertThat(edited.reviews().get(EDIT_STEP)).isEqualTo(created.reviews().get(CREATE_STEP));
        assertThat(edited.step(EDIT_STEP).refinementOutcome().type()).isEqualTo(
            RefinementOutcomeType.ALREADY_SATISFIED
        );
        assertThat(f.savedReviews()).isEqualTo(1);
        var kept = stored(edited, EDIT_STEP);
        assertThat(kept.status()).isEqualTo(ReviewedPlanStatus.READY);
        assertThat(kept.version()).isEqualTo(before.version());
        assertThat(kept.digest()).isEqualTo(before.digest());
        assertThat(kept.plan()).isEqualTo(before.plan());

        var saved = f.confirm(edited, EDIT_STEP);
        assertThat(saved.status()).isEqualTo(PlanStatus.SUCCEEDED);
        assertThat(saved.goals())
            .extracting(AssistantProtocol.Goal::disposition)
            .containsOnly(GoalDisposition.VERIFIED);
        assertThat(f.support.mutations.get(AgentTool.CREATE_DASHBOARD)).hasValue(1);
        assertThat(f.draft().path("definition")).isEqualTo(
            f.support.mapper.valueToTree(definition(before)).get(0)
        );
        f.assertScriptConsumed();
    }

    @Test
    void satisfiedRequestOnASavedDashboardFinishesFromItsReceiptWithoutAnotherWrite() {
        var created = f.confirm(create(), CREATE_STEP);
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, EDIT_STEP, DashboardSkillContract.UPDATE, EDIT_GOAL)
        );
        f.script(step -> f.rename(DashboardSkillContract.UPDATE, NAME));
        var edited = f.send(null, "Name it Overview");

        assertThat(edited.status()).as(f.describe(edited)).isEqualTo(PlanStatus.SUCCEEDED);
        assertThat(edited.step(EDIT_STEP).status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(edited.step(EDIT_STEP).refinementOutcome().type()).isEqualTo(
            RefinementOutcomeType.ALREADY_SATISFIED
        );
        assertThat(edited.goals().getFirst().disposition()).isEqualTo(GoalDisposition.VERIFIED);
        assertThat(edited.reviews().get(EDIT_STEP)).isEqualTo(created.reviews().get(CREATE_STEP));
        assertThat(f.savedReviews()).isEqualTo(1);
        assertThat(f.support.mutations.get(AgentTool.UPDATE_DASHBOARD_DRAFT)).isNull();
        f.assertScriptConsumed();
    }

    @Test
    void unrequestedOwnerChangeIsRejectedBeforeAReviewIsSaved() {
        var created = create();
        f.ownerFault(definition ->
            ((ObjectNode) definition.at("/widgets/0/payload")).put("text", "Changed by the owner")
        );
        var failed = refine(created, f.rename(DashboardSkillContract.REFINE, OTHER_NAME));

        assertThat(failed.status()).as(f.describe(failed)).isEqualTo(PlanStatus.FAILED);
        var failedStep = failed.step(EDIT_STEP);
        assertThat(failedStep.status()).isEqualTo(StepStatus.FAILED);
        assertThat(failedStep.diagnostic().code()).isEqualTo(
            VerificationCheck.WIDGET_FIELD_PRESERVED.name()
        );
        assertThat(failedStep.diagnostic().retriable()).isFalse();
        assertThat(failedStep.diagnostic().fieldPaths()).anyMatch(path ->
            path.endsWith("payload/text")
        );
        var outcome = failedStep.refinementOutcome();
        assertThat(outcome.type()).isEqualTo(RefinementOutcomeType.REJECTED);
        assertThat(outcome.openGoalIds()).containsExactly(EDIT_GOAL);
        assertThat(outcome.settledGoalIds()).containsExactly(CREATE_GOAL);
        assertThat(f.savedReviews()).isEqualTo(1);
        assertThat(failed.focus().reviewId()).isEqualTo(reviewId(created, CREATE_STEP));
        assertThat(failed.goals())
            .extracting(AssistantProtocol.Goal::disposition)
            .containsOnly(GoalDisposition.PENDING);

        // The next edit starts from the accepted version and still owes the rejected request.
        f.ownerFault(definition -> {});
        f.script(planner ->
            f.amend(
                LATER_STEP,
                DashboardSkillContract.REFINE,
                EDIT_STEP,
                LATER_GOAL,
                CREATE_GOAL,
                EDIT_GOAL
            )
        );
        f.script(step ->
            f.operations(
                DashboardSkillContract.REFINE,
                operation("rename_dashboard", "name", EDIT_GOAL).put("name", OTHER_NAME),
                note("extra", LATER_GOAL)
            )
        );
        var recovered = f.send(failed, "Also add a second note");
        assertThat(recovered.status())
            .as(f.describe(recovered))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        assertThat(recovered.step(LATER_STEP).refinementOutcome().settledGoalIds()).containsExactly(
            CREATE_GOAL,
            EDIT_GOAL,
            LATER_GOAL
        );
        f.assertScriptConsumed();
    }

    @Test
    void omittedGoalIsRejectedOnceAndTheExistingRepairMustServeIt() {
        f.script(planner ->
            f.plan(
                PlannerDecision.PLAN,
                CREATE_STEP,
                DashboardSkillContract.CREATE,
                CREATE_GOAL,
                NOTE_GOAL
            )
        );
        f.script(step -> f.needContext());
        f.script(step -> {
            assertThat(f.lastRequest()).contains("goalIds", CREATE_GOAL, NOTE_GOAL);
            return creation(CREATE_GOAL);
        });
        f.script(step -> {
            assertThat(f.lastRequest()).contains(VerificationCheck.GOAL_COVERED.name(), NOTE_GOAL);
            return creation(NOTE_GOAL);
        });
        var created = f.send(null, "Create an overview and add a note about the pump");

        assertThat(created.status())
            .as(f.describe(created))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        assertThat(created.step(CREATE_STEP).refinementOutcome().settledGoalIds()).containsExactly(
            CREATE_GOAL,
            NOTE_GOAL
        );
        assertThat(f.savedReviews()).isEqualTo(1);
        f.assertScriptConsumed();
    }

    @Test
    void unprovenNoChangeIsReturnedToTheModelAndNeverClaimsCompletion() {
        var created = create();
        f.script(planner ->
            f.amend(EDIT_STEP, DashboardSkillContract.REFINE, CREATE_STEP, EDIT_GOAL, CREATE_GOAL)
        );
        f.script(step -> noChange());
        f.script(step -> {
            assertThat(f.lastRequest()).contains("DASHBOARD_NO_CHANGE_UNPROVEN");
            return noChange();
        });
        var failed = f.send(created, "Move the note to the top");

        assertThat(failed.status()).as(f.describe(failed)).isEqualTo(PlanStatus.FAILED);
        assertThat(failed.goals())
            .extracting(AssistantProtocol.Goal::disposition)
            .containsOnly(GoalDisposition.PENDING);
        assertThat(failed.focus().reviewId()).isEqualTo(reviewId(created, CREATE_STEP));
        assertThat(f.savedReviews()).isEqualTo(1);
        f.assertScriptConsumed();
    }

    @Test
    void keepingAVersionReturnsItAndLeavesTheRequestOpen() {
        var created = create();
        var kept = refine(
            created,
            f.operations(
                DashboardSkillContract.REFINE,
                f.support.mapper.createObjectNode().put("op", "keep_review").put("id", "keep")
            )
        );

        assertThat(kept.status()).as(f.describe(kept)).isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        assertThat(kept.reviews().get(EDIT_STEP)).isEqualTo(created.reviews().get(CREATE_STEP));
        var outcome = kept.step(EDIT_STEP).refinementOutcome();
        assertThat(outcome.type()).isEqualTo(RefinementOutcomeType.KEPT);
        assertThat(outcome.openGoalIds()).containsExactly(EDIT_GOAL);
        assertThat(f.savedReviews()).isEqualTo(1);

        var saved = f.confirm(kept, EDIT_STEP);
        assertThat(saved.goals())
            .filteredOn(goal -> goal.goalId().equals(EDIT_GOAL))
            .extracting(AssistantProtocol.Goal::disposition)
            .containsExactly(GoalDisposition.PENDING);
        f.assertScriptConsumed();
    }

    @Test
    void restoringReturnsTheExactSavedDefinitionAndDigest() {
        var created = create();
        var original = stored(created, CREATE_STEP);
        var edited = refine(created, f.rename(DashboardSkillContract.REFINE, OTHER_NAME));
        f.script(planner ->
            f.amend(
                LATER_STEP,
                DashboardSkillContract.REFINE,
                EDIT_STEP,
                LATER_GOAL,
                CREATE_GOAL,
                EDIT_GOAL
            )
        );
        f.script(step ->
            f.operations(
                DashboardSkillContract.REFINE,
                operation("restore_review", "back", LATER_GOAL).put("restoreSteps", 1)
            )
        );
        var restored = f.send(edited, "Return the first version");

        assertThat(restored.status())
            .as(f.describe(restored))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        var outcome = restored.step(LATER_STEP).refinementOutcome();
        assertThat(outcome.type()).isEqualTo(RefinementOutcomeType.RESTORED);
        assertThat(outcome.changes())
            .extracting(AssistantProtocol.RefinementChange::kind)
            .containsExactly(RefinementChangeKind.DASHBOARD_RENAMED);
        var saved = stored(restored, LATER_STEP);
        assertThat(definition(saved)).isEqualTo(definition(original));
        assertThat(parameter(saved, "prepareDigest")).isEqualTo(
            parameter(original, "prepareDigest")
        );
        f.assertScriptConsumed();
    }

    private IntentPlans.State create() {
        f.script(planner ->
            f.plan(PlannerDecision.PLAN, CREATE_STEP, DashboardSkillContract.CREATE, CREATE_GOAL)
        );
        f.script(step -> f.needContext());
        f.script(step -> f.create(NAME));
        var prepared = f.send(null, "Create a dashboard with a note");
        assertThat(prepared.status())
            .as(f.describe(prepared))
            .isEqualTo(PlanStatus.WAITING_CONFIRMATION);
        return prepared;
    }

    private IntentPlans.State refine(IntentPlans.State state, ObjectNode response) {
        f.script(planner ->
            f.amend(EDIT_STEP, DashboardSkillContract.REFINE, CREATE_STEP, EDIT_GOAL, CREATE_GOAL)
        );
        f.script(step -> response);
        return f.send(state, "Change this dashboard");
    }

    /** The name serves the first goal; the note serves the given one. */
    private ObjectNode creation(String noteGoal) {
        var response = f.create(NAME);
        var operations = response.withArray("/command/payload/operations");
        ((ObjectNode) operations.get(0)).putArray("goalIds").add(CREATE_GOAL);
        ((ObjectNode) operations.get(1)).putArray("goalIds").add(noteGoal);
        return response;
    }

    private ObjectNode note(String id, String goal) {
        return operation("add_note", id, goal).put("title", NOTE_TITLE).put("text", "Oil level");
    }

    private ObjectNode operation(String op, String id, String goal) {
        var operation = f.support.mapper.createObjectNode().put("op", op).put("id", id);
        // Only a step with several open goals has the field in its contract.
        if (!op.equals("restore_review")) {
            operation.putArray("goalIds").add(goal);
        }
        return operation;
    }

    private ObjectNode noChange() {
        var response = f.step(StepOutcome.NO_CHANGE);
        response.putArray("goalIds").add(EDIT_GOAL);
        return response;
    }

    private PlanStore.Stored stored(IntentPlans.State state, String step) {
        return f.support.reviews.find(
            state.reviews().get(step).reviewId(),
            f.support.session.owner()
        );
    }

    private static String reviewId(IntentPlans.State state, String step) {
        return state.reviews().get(step).reviewId().toString();
    }

    private static Object definition(PlanStore.Stored review) {
        return parameter(review, "definition");
    }

    private static Object parameter(PlanStore.Stored review, String name) {
        return List.of(review.plan().actions().getFirst().parameters().get(name));
    }
}
