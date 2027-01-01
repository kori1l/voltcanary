package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.conversation.ConversationRequestStatus;
import com.voltcanary.aiagent.conversation.ConversationStore;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.llm.adapter.AiModelResolver;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanActions;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.repository.AiModelConfigRepository;
import com.voltcanary.aiagent.service.AiAgentOrchestrator;
import com.voltcanary.aiagent.service.PrimaryAssistant;
import com.voltcanary.aiagent.service.PrimaryRuntime;
import com.voltcanary.aiagent.settings.PrimaryAssistantProperties;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Independent reviewed steps of one plan may execute together; other work in the plan may not. */
class ParallelConfirmationTest {

    private static final int WAIT_SECONDS = 10;
    private static final List<String> STEPS = List.of("north", "south");

    private final ExecutorService threads = Executors.newFixedThreadPool(STEPS.size());
    private IntentScenarioSupport f;
    private OrchestrationPorts.Receipts receipts;
    private IntentPlans.State waiting;

    @BeforeEach
    void prepareTwoReviews() throws Exception {
        f = new IntentScenarioSupport();
        receipts = mock(OrchestrationPorts.Receipts.class, delegatesTo(f.receipts));
        var runtime = f.orchestration(new TwoDevices());
        var first = f.send(runtime, null, "Add two buses, North and South");
        waiting = f.send(runtime, first, "Prepare the second one");
        assertThat(waiting.steps())
            .extracting(AssistantProtocol.StepState::status)
            .containsOnly(StepStatus.WAITING_CONFIRMATION);
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    @Test
    void twoConfirmationsExecuteAtTheSameTimeAndKeepBothResults() throws Exception {
        // Each execution waits for the other, so a serialized plan cannot pass this barrier.
        var together = new CyclicBarrier(STEPS.size());
        doAnswer(call -> {
            together.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return f.receipts.execute(call.getArgument(0), call.getArgument(1));
        })
            .when(receipts)
            .execute(any(), any());
        var assistant = assistant();
        var confirmations = STEPS.stream()
            .map(step -> CompletableFuture.runAsync(() -> confirm(assistant, step), threads))
            .toList();
        for (var confirmation : confirmations) {
            confirmation.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        var saved = f.store.read(f.session.owner(), waiting.planId());
        assertThat(saved.status()).isEqualTo(PlanStatus.SUCCEEDED);
        assertThat(saved.facts()).hasSize(STEPS.size());
        assertThat(saved.facts())
            .extracting(fact -> fact.fact().value())
            .doesNotHaveDuplicates();
        assertThat(f.mutations.get(AgentTool.CREATE_DEVICE)).hasValue(STEPS.size());
        assertThat(
            f.jdbc.queryForObject(
                "select count(*) from ai_conversation_requests where status<>?",
                Long.class,
                ConversationRequestStatus.COMPLETED.name()
            )
        ).isZero();
    }

    @Test
    void aFailedExecutionDoesNotChangeTheOtherStepsResult() throws Exception {
        var together = new CyclicBarrier(STEPS.size());
        UUID failing = waiting.reviews().get(STEPS.getFirst()).reviewId();
        doAnswer(call -> {
            together.await(WAIT_SECONDS, TimeUnit.SECONDS);
            IntentPlans.Review review = call.getArgument(0);
            if (review.reviewId().equals(failing)) {
                throw new IllegalStateException("lost reply");
            }
            return f.receipts.execute(review, call.getArgument(1));
        })
            .when(receipts)
            .execute(any(), any());
        var assistant = assistant();
        var confirmations = STEPS.stream()
            .map(step -> CompletableFuture.runAsync(() -> confirm(assistant, step), threads))
            .toList();
        for (var confirmation : confirmations) {
            confirmation.get(WAIT_SECONDS, TimeUnit.SECONDS);
        }

        var saved = f.store.read(f.session.owner(), waiting.planId());
        assertThat(saved.step(STEPS.getFirst()).status()).isEqualTo(StepStatus.UNKNOWN);
        assertThat(saved.step(STEPS.getLast()).status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(saved.status()).isEqualTo(PlanStatus.FAILED);
        assertThat(saved.facts()).hasSize(1);
    }

    @Test
    void aMessageAndARepeatedConfirmationStillWaitForTheRunningOne() throws Exception {
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            running.countDown();
            if (!release.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException();
            }
            return f.receipts.execute(call.getArgument(0), call.getArgument(1));
        })
            .when(receipts)
            .execute(any(), any());
        var assistant = assistant();
        var confirmation = CompletableFuture.runAsync(
            () -> confirm(assistant, STEPS.getFirst()),
            threads
        );
        assertThat(running.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        try {
            var current = f.store.read(f.session.owner(), waiting.planId());
            assertThatThrownBy(() ->
                f.send(f.orchestration(new TwoDevices()), current, "Change the name")
            ).hasMessage("TURN_IN_PROGRESS");
            // The same reviewed step cannot be dispatched twice, even under another request ID.
            assertThatThrownBy(() -> f.confirm(current, STEPS.getFirst())).hasMessage(
                "REVIEW_CONFIRMATION_CHANGED"
            );
        } finally {
            release.countDown();
        }
        confirmation.get(WAIT_SECONDS, TimeUnit.SECONDS);
        var saved = f.store.read(f.session.owner(), waiting.planId());
        assertThat(saved.step(STEPS.getFirst()).status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(saved.step(STEPS.getLast()).status()).isEqualTo(StepStatus.WAITING_CONFIRMATION);
        assertThat(f.mutations.get(AgentTool.CREATE_DEVICE)).hasValue(1);
    }

    private void confirm(PrimaryAssistant assistant, String step) {
        var review = waiting.reviews().get(step);
        assistant.execute(
            f.session.user(),
            review.reviewId(),
            true,
            review.version(),
            review.digest(),
            f.session.authorization()
        );
    }

    private PrimaryAssistant assistant() {
        var actions = new IntentPlanActions(
            f.store,
            receipts,
            f.mapper,
            f.validator,
            f.traces,
            f.ledger(),
            f.runner
        );
        var runtime = mock(PrimaryRuntime.class);
        when(runtime.actions()).thenReturn(actions);
        var journal = mock(PrimaryOrchestrationJournal.class);
        waiting
            .reviews()
            .forEach((step, review) ->
                when(journal.review(f.session.owner(), review.reviewId())).thenReturn(
                    Optional.of(new PrimaryOrchestrationJournal.Binding(waiting.planId(), step))
                )
            );
        var response = mock(PlanResponse.class, RETURNS_DEEP_STUBS);
        var reviews = mock(AiAgentOrchestrator.class);
        when(reviews.getPlan(any(), any(), any())).thenReturn(response);
        return new PrimaryAssistant(
            runtime,
            journal,
            f.store,
            mock(ConversationStore.class),
            reviews,
            mock(AiModelResolver.class),
            mock(AiModelConfigRepository.class),
            f.contexts,
            f.mapper,
            new PrimaryAssistantProperties(),
            null,
            f.clock
        );
    }

    /** Two independent creations, prepared one after another. */
    private final class TwoDevices implements OrchestrationPorts.Models {

        @Override
        public AssistantProtocol.PlannerResponse plan(
            IntentPlans.ModelInput input,
            OrchestrationPorts.Session session,
            UUID call
        ) {
            if (!input.state().steps().isEmpty()) {
                return f.continued(STEPS.getLast());
            }
            return f.plan(
                input,
                STEPS.stream()
                    .map(step ->
                        new AssistantProtocol.StepProposal(
                            step,
                            "CREATE_DEVICE",
                            List.of(),
                            List.of(),
                            List.of("goal-" + step)
                        )
                    )
                    .toList()
            );
        }

        @Override
        public AssistantProtocol.StepResponse step(
            IntentPlans.ModelInput input,
            OrchestrationPorts.Session session,
            UUID call
        ) {
            String step = input
                .state()
                .steps()
                .stream()
                .filter(item -> item.status() == StepStatus.PREPARING)
                .findFirst()
                .orElseThrow()
                .stepId();
            return f.prepared("CREATE_DEVICE", f.mapper.valueToTree(Map.of("name", step)));
        }
    }
}
