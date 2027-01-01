package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.BindingKind;
import com.voltcanary.aiagent.orchestration.contract.ControlAction;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepOutcome;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.common.test.LanguageFixtures;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IntentWorkflowScenarioTest {

    @Test
    void dependentReviewedWorkflowKeepsQuestionReceiptsAndCrossPlanIdentity() throws Exception {
        var f = new IntentScenarioSupport();
        f.jdbc.update(
            "update ai_conversations set expires_at=? where id=?",
            Timestamp.from(f.now.plus(Duration.ofDays(90))),
            f.conversation
        );
        var plannerCalls = new AtomicInteger();
        var stepCalls = new AtomicInteger();
        OrchestrationPorts.Models fixtureModel = new OrchestrationPorts.Models() {
            public AssistantProtocol.PlannerResponse plan(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                plannerCalls.incrementAndGet();
                if (!input.state().steps().isEmpty()) {
                    return f.continued(
                        input
                            .state()
                            .steps()
                            .stream()
                            .filter(step -> step.status() == StepStatus.READY)
                            .findFirst()
                            .orElseThrow()
                            .stepId()
                    );
                }
                if (!input.state().facts().isEmpty()) {
                    var device = input
                        .state()
                        .facts()
                        .stream()
                        .filter(item -> item.type().equals("device-id"))
                        .findFirst()
                        .orElseThrow();
                    return f.plan(
                        input,
                        List.of(
                            new AssistantProtocol.StepProposal(
                                "next-dashboard",
                                "CREATE_DASHBOARD",
                                List.of(),
                                List.of(
                                    new AssistantProtocol.Input(
                                        "deviceId",
                                        new AssistantProtocol.BindingFactRef(
                                            BindingKind.FACT_REF,
                                            device.fact().factId()
                                        )
                                    )
                                ),
                                List.of("next-goal")
                            )
                        )
                    );
                }
                return f.plan(
                    input,
                    List.of(
                        new AssistantProtocol.StepProposal(
                            "device",
                            "CREATE_DEVICE",
                            List.of(),
                            List.of(),
                            List.of("device-goal")
                        ),
                        new AssistantProtocol.StepProposal(
                            "feed",
                            "CONNECT_SOURCE",
                            List.of("device"),
                            List.of(
                                new AssistantProtocol.Input(
                                    "deviceId",
                                    new AssistantProtocol.BindingStepOutput(
                                        BindingKind.STEP_OUTPUT,
                                        "device",
                                        "deviceId"
                                    )
                                )
                            ),
                            List.of("feed-goal")
                        ),
                        new AssistantProtocol.StepProposal(
                            "dashboard",
                            "CREATE_DASHBOARD",
                            List.of("device", "feed"),
                            List.of(
                                new AssistantProtocol.Input(
                                    "deviceId",
                                    new AssistantProtocol.BindingStepOutput(
                                        BindingKind.STEP_OUTPUT,
                                        "device",
                                        "deviceId"
                                    )
                                ),
                                new AssistantProtocol.Input(
                                    "sourceId",
                                    new AssistantProtocol.BindingStepOutput(
                                        BindingKind.STEP_OUTPUT,
                                        "feed",
                                        "sourceId"
                                    )
                                )
                            ),
                            List.of("dashboard-goal")
                        )
                    )
                );
            }

            public AssistantProtocol.StepResponse step(
                IntentPlans.ModelInput input,
                OrchestrationPorts.Session session,
                UUID call
            ) {
                stepCalls.incrementAndGet();
                var step = input
                    .state()
                    .steps()
                    .stream()
                    .filter(item -> item.status() == StepStatus.PREPARING)
                    .findFirst()
                    .orElseThrow();
                if (step.intentId().equals("CREATE_DEVICE")) {
                    if (input.token().answeredQuestion() == null) {
                        return new AssistantProtocol.StepResponseQuestion(
                            "assistant-v2",
                            "step.response",
                            StepOutcome.QUESTION,
                            LanguageFixtures.text(
                                "ai-agent-service-ru-fixtures",
                                "IntentWorkflowScenarioTest.sample1"
                            ),
                            new AssistantProtocol.Question(
                                LanguageFixtures.text(
                                    "ai-agent-service-ru-fixtures",
                                    "IntentWorkflowScenarioTest.sample2"
                                ),
                                List.of("name"),
                                List.of(
                                    new AssistantProtocol.QuestionChoicesItem(
                                        "bus22",
                                        List.of(
                                            new AssistantProtocol.Input(
                                                "name",
                                                new AssistantProtocol.BindingLiteral(
                                                    BindingKind.LITERAL,
                                                    f.mapper.valueToTree("bus22")
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        );
                    }
                    assertEquals(
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "IntentWorkflowScenarioTest.sample3"
                        ),
                        input.token().answeredQuestion().question().text()
                    );
                    assertEquals("bus22", input.currentMessage().text());
                    return f.prepared(
                        step.intentId(),
                        f.mapper.createObjectNode().put("name", input.currentMessage().text())
                    );
                }
                var payload = f.mapper.createObjectNode();
                input.resolvedInputs().forEach(payload::set);
                if (step.intentId().equals("CREATE_DASHBOARD")) {
                    payload.put(
                        "name",
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "IntentWorkflowScenarioTest.sample4"
                        )
                    );
                }
                return f.prepared(step.intentId(), payload);
            }
        };
        var runtime = f.orchestration(fixtureModel);
        var first = f.submit(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "IntentWorkflowScenarioTest.sample5"
            ),
            0,
            null
        );
        var state = runtime.submit(f.session, f.conversation, null, first, "policy", "1", f.skills);
        assertEquals(PlanStatus.WAITING_INPUT, state.status());
        assertEquals(1, plannerCalls.get());
        assertEquals(1, stepCalls.get());
        assertEquals(0, f.mutations.size());
        var question = state.pendingQuestion();
        assertNotNull(question.questionId());
        String originalMessage = state.goals().getFirst().sourceMessageId();
        UUID plan = state.planId();
        f.restart();
        assertEquals(question, f.store.read(f.session.owner(), plan).pendingQuestion());
        runtime = f.orchestration(fixtureModel);
        var reply = f.submit("bus22", state.revision(), state.pendingQuestion().questionId());
        state = runtime.submit(f.session, f.conversation, plan, reply, "policy", "1", f.skills);
        int callsAfterReply = plannerCalls.get() + stepCalls.get();
        runtime.submit(f.session, f.conversation, plan, reply, "policy", "1", f.skills);
        assertEquals(
            callsAfterReply,
            plannerCalls.get() + stepCalls.get(),
            "answered-question identity must not break duplicate delivery"
        );
        assertEquals(1, plannerCalls.get(), "known step reply must not add a router call");
        assertEquals(PlanStatus.WAITING_CONFIRMATION, state.status());
        assertTrue(f.mutations.isEmpty(), "preparation must never execute domain mutations");
        var review = state.reviews().get("device");
        var wrong = new AssistantProtocol.ConfirmationRequest(
            "assistant-v2",
            "confirmation.request",
            UUID.randomUUID().toString(),
            "device",
            review.reviewId().toString(),
            state.revision(),
            (long) review.version(),
            "wrong-digest"
        );
        assertThrows(IntentPlans.Rejected.class, () -> f.actions().confirm(f.session, plan, wrong));
        assertTrue(f.mutations.isEmpty());
        state = f.store.read(f.session.owner(), plan);
        var accepted = new AssistantProtocol.ConfirmationRequest(
            "assistant-v2",
            "confirmation.request",
            UUID.randomUUID().toString(),
            "device",
            review.reviewId().toString(),
            state.revision(),
            (long) review.version(),
            review.digest()
        );
        state = f.actions().confirm(f.session, plan, accepted);
        f.actions().confirm(f.session, plan, accepted);
        assertEquals(1, f.mutations.get(AgentTool.CREATE_DEVICE).get());
        assertEquals(StepStatus.SUCCEEDED, state.step("device").status());
        assertEquals(StepStatus.READY, state.step("feed").status());
        assertEquals(StepStatus.BLOCKED, state.step("dashboard").status());
        String deviceId = state.facts().getFirst().fact().value().asText();
        assertTrue(
            f.jdbc.queryForObject(
                "select p.retain_until>=c.expires_at from ai_reviewed_plans p cross join ai_conversations c where p.id=? and c.id=?",
                Boolean.class,
                review.reviewId(),
                f.conversation
            )
        );
        assertEquals(originalMessage, state.facts().getFirst().fact().sourceMessageId());
        f.outcomes.put(AgentTool.CREATE_DATA_SOURCE, new ArrayList<>(List.of("FAILED", "SUCCESS")));
        state = f.send(
            runtime,
            state,
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "IntentWorkflowScenarioTest.sample6"
            )
        );
        state = f.confirm(state, "feed");
        assertEquals(StepStatus.FAILED, state.step("feed").status());
        assertEquals(StepStatus.SUCCEEDED, state.step("device").status());
        state = f
            .actions()
            .control(
                f.session,
                plan,
                new AssistantProtocol.ControlRequest(
                    "assistant-v2",
                    "control.request",
                    UUID.randomUUID().toString(),
                    state.revision(),
                    ControlAction.RETRY,
                    "feed"
                )
            );
        assertEquals(StepStatus.READY, state.step("feed").status());
        assertEquals(1, f.mutations.get(AgentTool.CREATE_DEVICE).get());
        state = f.send(runtime, state, "Continue with the same device");
        state = f.confirm(state, "feed");
        assertEquals(StepStatus.SUCCEEDED, state.step("feed").status());
        assertEquals(2, f.mutations.get(AgentTool.CREATE_DATA_SOURCE).get());
        f.outcomes.put(AgentTool.CREATE_DASHBOARD, new ArrayList<>(List.of("UNKNOWN", "SUCCESS")));
        state = f.send(runtime, state, "Maintenant le tableau de bord");
        state = f.confirm(state, "dashboard");
        assertEquals(StepStatus.UNKNOWN, state.step("dashboard").status());
        assertEquals(1, f.mutations.get(AgentTool.CREATE_DASHBOARD).get());
        f.restart();
        state = f
            .actions()
            .control(
                f.session,
                plan,
                new AssistantProtocol.ControlRequest(
                    "assistant-v2",
                    "control.request",
                    UUID.randomUUID().toString(),
                    state.revision(),
                    ControlAction.RETRY,
                    "dashboard"
                )
            );
        assertEquals(PlanStatus.SUCCEEDED, state.status());
        assertEquals(
            1,
            f.mutations.get(AgentTool.CREATE_DASHBOARD).get(),
            "UNKNOWN reconciliation must not create again"
        );
        assertEquals(3, f.store.resources(f.session.owner(), f.conversation, 0, 100).size());
        int beforeRead = plannerCalls.get() + stepCalls.get();
        f.store.read(f.session.owner(), plan);
        f.store.resources(f.session.owner(), f.conversation, 0, 100);
        assertEquals(beforeRead, plannerCalls.get() + stepCalls.get());
        runtime = f.orchestration(fixtureModel);
        var newPlan = f.send(
            runtime,
            null,
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "IntentWorkflowScenarioTest.sample7"
            )
        );
        assertFalse(newPlan.planId().equals(plan));
        assertEquals(
            deviceId,
            newPlan
                .facts()
                .stream()
                .filter(item -> item.type().equals("device-id"))
                .findFirst()
                .orElseThrow()
                .fact()
                .value()
                .asText()
        );
        assertEquals(PlanStatus.WAITING_CONFIRMATION, newPlan.status());
        assertEquals(1, f.mutations.get(AgentTool.CREATE_DEVICE).get());
        f.deletedResources.add(deviceId);
        int beforeDeletedSelection = plannerCalls.get() + stepCalls.get();
        var unavailable = f.send(
            runtime,
            newPlan,
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "IntentWorkflowScenarioTest.sample8"
            )
        );
        assertEquals(PlanStatus.FAILED, unavailable.status());
        assertEquals(
            beforeDeletedSelection,
            plannerCalls.get() + stepCalls.get(),
            "deleted selections must fail before a model call or fallback"
        );
        assertEquals(1, f.mutations.get(AgentTool.CREATE_DEVICE).get());
        var foreign = new AuthorizedPlanningContextScopeFixture();
        assertThrows(IntentPlans.Rejected.class, () -> f.store.read(foreign.scope(), plan));
        assertThrows(IntentPlans.Rejected.class, () ->
            f.store.resources(foreign.scope(), f.conversation, 0, 10)
        );
    }

    private record AuthorizedPlanningContextScopeFixture(UUID id) {
        private AuthorizedPlanningContextScopeFixture() {
            this(UUID.randomUUID());
        }

        AuthorizedPlanningContext.Scope scope() {
            return new AuthorizedPlanningContext.Scope(id, id);
        }
    }
}
