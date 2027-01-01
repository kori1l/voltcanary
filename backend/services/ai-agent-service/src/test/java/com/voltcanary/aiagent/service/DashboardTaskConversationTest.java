package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.DashboardTurnMetadata;
import com.voltcanary.aiagent.dto.PlanRequest;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.port.DashboardTasks;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DashboardTaskConversationTest {

    private final DashboardTasks tasks = mock(DashboardTasks.class);
    private final AiAgentOrchestrator orchestrator = mock(AiAgentOrchestrator.class);
    private final AuthorizedPlanningContext contexts = mock(AuthorizedPlanningContext.class);
    private final PlanClarifications clarifications = mock(PlanClarifications.class);
    private final DashboardPlanningContext routing = mock(DashboardPlanningContext.class);
    private final AuthenticatedUser user = new AuthenticatedUser(
        UUID.randomUUID(),
        "qa@example.invalid",
        UserRole.USER
    );
    private final AuthorizedPlanningContext.Scope scope = new AuthorizedPlanningContext.Scope(
        user.userId(),
        UUID.randomUUID()
    );
    private final AtomicReference<DashboardTaskState> persisted = new AtomicReference<>();
    private final AtomicReference<DashboardTurn> recorded = new AtomicReference<>();
    private DashboardTaskConversation conversation;

    @BeforeEach
    void setup() {
        when(contexts.scope(user, "auth")).thenReturn(scope);
        when(routing.requested(anyString())).thenReturn(true);
        when(tasks.request(any(), any(), any())).thenAnswer(call ->
            Optional.ofNullable(recorded.get()).filter(turn ->
                turn.requestId().equals(call.getArgument(2))
            )
        );
        when(tasks.accept(any(), any(), any(), any(Boolean.class))).thenAnswer(call -> {
            DashboardTaskState state = call.getArgument(0);
            DashboardTurn turn = call.getArgument(1);
            var next = state.begin(turn.turnId(), turn.message());
            persisted.set(next);
            return next;
        });
        doAnswer(call -> {
            persisted.set(call.getArgument(0));
            return null;
        })
            .when(tasks)
            .checkpoint(any());
        doAnswer(call -> {
            persisted.set(call.getArgument(0));
            recorded.set(call.getArgument(1));
            return null;
        })
            .when(tasks)
            .finish(any(), any());
        when(tasks.find(any(), any(), any(), any())).thenAnswer(call -> persisted.get());
        conversation = new DashboardTaskConversation(
            tasks,
            orchestrator,
            contexts,
            clarifications,
            routing,
            new PlanningInputGuard(),
            new DashboardTaskTurns(
                tasks,
                orchestrator,
                new PlanningInputGuard(),
                new AiTaskProperties(),
                new ObjectMapper(),
                Clock.systemUTC()
            )
        );
    }

    @Test
    void nameIsCheckpointedBeforeAProviderFailureAndDuplicateDeliveryDoesNotCallItAgain() {
        var request = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample1"
            ),
            UUID.randomUUID()
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenAnswer(call -> {
            assertThat(persisted.get().name().value()).isEqualTo(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample2"
                )
            );
            throw AiAgentFailure.PROVIDER_FAILED.because("provider unavailable");
        });
        assertThatThrownBy(() -> conversation.create(user, request, "auth")).isInstanceOf(
            ApplicationFailure.class
        );
        assertThat(persisted.get().status()).isEqualTo(DashboardTaskState.Status.FAILED);
        assertThat(persisted.get().lastAcceptedReviewId()).isNull();
        assertThat(persisted.get().pending().getFirst().request()).isEqualTo(request.message());
        assertThatThrownBy(() -> conversation.create(user, request, "auth")).isInstanceOfSatisfying(
            ApplicationFailure.class,
            error -> assertThat(error.kind()).isEqualTo(FailureKind.BAD_DEPENDENCY_RESPONSE)
        );
        verify(orchestrator).createPlan(
            eq(user),
            anyString(),
            anyMap(),
            isNull(),
            isNull(),
            eq("auth"),
            any()
        );
    }

    @Test
    void modelNameGroundedInTheUserTurnSurvivesPreparationFailure() {
        var request = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample3"
            ),
            UUID.randomUUID()
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenAnswer(call -> {
            Consumer<String> checkpoint = call.getArgument(6);
            checkpoint.accept(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample4"
                )
            );
            assertThat(persisted.get().name().value()).isEqualTo(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample5"
                )
            );
            return response("FAILED", "Technical preparation failed");
        });
        var response = conversation.create(user, request, "auth");
        assertThat(response.task().name()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample6"
            )
        );
        assertThat(response.task().failureCategory()).isEqualTo("PREPARATION_FAILED");
        assertThat(response.task().lastAcceptedReviewId()).isNull();
    }

    @Test
    void proposedNameDoesNotBecomeAnExplicitFactAndReadyCandidateDoesNotClearPendingGoals() {
        var request = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample7"
            ),
            UUID.randomUUID()
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenAnswer(call -> {
            Consumer<String> checkpoint = call.getArgument(6);
            checkpoint.accept("Invented model name");
            return response("READY", "Preview");
        });
        var response = conversation.create(user, request, "auth");
        assertThat(response.task().name()).isNull();
        assertThat(response.task().lastAcceptedReviewId()).isEqualTo(response.planId());
        assertThat(response.task().pending()).allMatch(
            change -> change.disposition() == DashboardTaskState.Disposition.PENDING
        );
    }

    @Test
    void sameRequestIdentityWithAnotherPayloadConflictsBeforeAnotherProviderCall() {
        var first = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample8"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        conversation.create(user, first, "auth");
        var changed = new PlanRequest(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample9"
            ),
            Map.of(),
            null,
            null,
            first.requestId(),
            first.taskId(),
            first.branchId(),
            0L,
            null
        );
        assertThatThrownBy(() -> conversation.create(user, changed, "auth")).isInstanceOfSatisfying(
            ApplicationFailure.class,
            error -> assertThat(error.kind()).isEqualTo(FailureKind.CONFLICT)
        );
        verify(orchestrator).createPlan(
            eq(user),
            anyString(),
            anyMap(),
            isNull(),
            isNull(),
            eq("auth"),
            any()
        );
    }

    @Test
    void responseLossReplaysTheExactReview() {
        var request = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample10"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        var original = conversation.create(user, request, "auth");
        when(orchestrator.getPlan(user, ready.planId(), "auth")).thenReturn(ready);
        assertThat(conversation.create(user, request, "auth")).isEqualTo(original);
        verify(orchestrator).createPlan(
            eq(user),
            anyString(),
            anyMap(),
            isNull(),
            isNull(),
            eq("auth"),
            any()
        );
    }

    @Test
    void recoveryBeforeAnyReviewDoesNotInvokePlanningOrInventOne() {
        var request = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample11"
            ),
            UUID.randomUUID()
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenThrow(AiAgentFailure.PROVIDER_FAILED.because("unavailable"));
        assertThatThrownBy(() -> conversation.create(user, request, "auth")).isInstanceOf(
            ApplicationFailure.class
        );
        var recovered = conversation.recover(user, request.taskId(), request.branchId(), "auth");
        assertThat(recovered.lastReview()).isNull();
        assertThat(recovered.task().status()).isEqualTo(DashboardTaskState.Status.FAILED);
        verify(orchestrator, never()).getPlan(any(), any(), any());
    }

    @Test
    void retryOfAnInitialFailureContinuationCanReplayItsNowReadyReview() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample12"
            ),
            UUID.randomUUID()
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenThrow(AiAgentFailure.PROVIDER_FAILED.because("unavailable"));
        assertThatThrownBy(() -> conversation.create(user, initial, "auth")).isInstanceOf(
            ApplicationFailure.class
        );
        var next = new PlanRequest(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample13"
            ),
            Map.of(),
            null,
            null,
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            null
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        var result = conversation.create(user, next, "auth");
        when(orchestrator.getPlan(user, ready.planId(), "auth")).thenReturn(ready);
        assertThat(conversation.create(user, next, "auth")).isEqualTo(result);
    }

    @Test
    void recordedClarificationIsReadWithoutReopeningItsNowExecutedParent() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample14"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        conversation.create(user, initial, "auth");
        var root = recorded.get();
        when(tasks.review(scope.userId(), scope.accountId(), ready.planId())).thenReturn(
            Optional.of(root)
        );
        var parent = new AgentPlan(
            ready.planId(),
            user.userId(),
            initial.message(),
            "Preview",
            "Preview",
            List.of(),
            List.of(),
            Instant.now()
        );
        var stored = new PlanStore.Stored(
            parent,
            scope.accountId(),
            1,
            "digest",
            Instant.now().plusSeconds(3600),
            ReviewedPlanStatus.READY,
            null,
            List.of()
        );
        var input = Map.<String, Object>of("originalDashboardRequest", initial.message());
        when(
            clarifications.prepare(
                user,
                ready.planId(),
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample15"
                ),
                "auth"
            )
        )
            .thenReturn(
                new PlanClarifications.Continuation(
                    stored,
                    initial.message(),
                    input,
                    1,
                    List.of(
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "DashboardTaskConversationTest.sample16"
                        )
                    )
                )
            )
            .thenThrow(AiAgentFailure.PARENT_PLAN_CHANGED.because("Parent executed"));
        var child = response("READY", "Updated");
        when(
            orchestrator.clarify(
                eq(user),
                eq(ready.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenReturn(child);
        var metadata = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            ready.planId(),
            false
        );
        var result = conversation.clarify(
            user,
            ready.planId(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample17"
            ),
            metadata,
            "auth"
        );
        when(orchestrator.getPlan(user, child.planId(), "auth")).thenReturn(child);
        assertThat(
            conversation.clarify(
                user,
                ready.planId(),
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample18"
                ),
                metadata,
                "auth"
            )
        ).isEqualTo(result);
        verify(clarifications).prepare(
            user,
            ready.planId(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample19"
            ),
            "auth"
        );
    }

    @Test
    void labelledAcceptedDefaultIsSavedWithItsProvenanceBeforeProviderFailure() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample20"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        conversation.create(user, initial, "auth");
        link(
            ready,
            initial.message(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample21"
            ),
            Map.of(
                "priorSuggestedValues",
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardTaskConversationTest.sample22"
                    )
                )
            )
        );
        when(
            orchestrator.clarify(
                eq(user),
                eq(ready.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenAnswer(call -> {
            assertThat(persisted.get().name().value()).isEqualTo(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample23"
                )
            );
            assertThat(persisted.get().name().provenance()).isEqualTo(
                DashboardTaskState.Provenance.USER_ACCEPTED_DEFAULT
            );
            throw AiAgentFailure.PROVIDER_FAILED.because("unavailable");
        });
        var metadata = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            ready.planId(),
            true
        );
        assertThatThrownBy(() ->
            conversation.clarify(
                user,
                ready.planId(),
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample24"
                ),
                metadata,
                "auth"
            )
        ).isInstanceOf(ApplicationFailure.class);
        assertThat(persisted.get().name().value()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample25"
            )
        );
        assertThat(persisted.get().lastAcceptedReviewId()).isEqualTo(ready.planId());
    }

    @Test
    void explicitNameOverridesConflictingSuggestionAndModelOutput() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample26"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        conversation.create(user, initial, "auth");
        String answer = LanguageFixtures.text(
            "ai-agent-service-ru-fixtures",
            "DashboardTaskConversationTest.sample27"
        );
        link(
            ready,
            initial.message(),
            answer,
            Map.of(
                "priorSuggestedValues",
                Map.of(
                    "name",
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "DashboardTaskConversationTest.sample28"
                    )
                )
            )
        );
        when(
            orchestrator.clarify(
                eq(user),
                eq(ready.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenAnswer(call -> {
            Consumer<String> checkpoint = call.getArgument(5);
            checkpoint.accept(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample29"
                )
            );
            return response("FAILED", "Technical preparation failed");
        });
        var metadata = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            ready.planId(),
            true
        );
        conversation.clarify(user, ready.planId(), answer, metadata, "auth");
        assertThat(persisted.get().name().value()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample30"
            )
        );
        assertThat(persisted.get().name().provenance()).isEqualTo(
            DashboardTaskState.Provenance.USER_EXPLICIT
        );
    }

    @Test
    void aFailedNameReplyContinuesTheCurrentTaskRatherThanForkingItsOldQuestion() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample31"
            ),
            UUID.randomUUID()
        );
        var question = response(
            "NEEDS_INPUT",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample32"
            )
        );
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(question);
        conversation.create(user, initial, "auth");
        var questionTurn = recorded.get();
        when(tasks.review(scope.userId(), scope.accountId(), question.planId())).thenReturn(
            Optional.of(questionTurn)
        );
        var parent = new AgentPlan(
            question.planId(),
            user.userId(),
            initial.message(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample33"
            ),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample34"
            ),
            List.of(),
            List.of(),
            Instant.now()
        );
        var stored = new PlanStore.Stored(
            parent,
            scope.accountId(),
            1,
            "digest",
            Instant.now().plusSeconds(3600),
            ReviewedPlanStatus.NEEDS_INPUT,
            null,
            List.of()
        );
        when(
            clarifications.prepare(eq(user), eq(question.planId()), anyString(), eq("auth"))
        ).thenAnswer(call ->
            new PlanClarifications.Continuation(
                stored,
                initial.message(),
                Map.of(),
                1,
                List.of(call.<String>getArgument(2))
            )
        );
        when(
            orchestrator.clarify(
                eq(user),
                eq(question.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenThrow(AiAgentFailure.PROVIDER_FAILED.because("unavailable"));
        var first = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            question.planId(),
            false
        );
        assertThatThrownBy(() ->
            conversation.clarify(
                user,
                question.planId(),
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample35"
                ),
                first,
                "auth"
            )
        ).isInstanceOf(ApplicationFailure.class);
        var ready = response("READY", "Prepared");
        when(
            orchestrator.clarify(
                eq(user),
                eq(question.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenAnswer(call -> {
            assertThat(((Map<?, ?>) call.getArgument(4)).get("name")).isEqualTo(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample36"
                )
            );
            return ready;
        });
        var retry = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            2L,
            question.planId(),
            false
        );
        var result = conversation.clarify(
            user,
            question.planId(),
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample37"
            ),
            retry,
            "auth"
        );
        assertThat(result.task().branchId()).isEqualTo(initial.branchId());
        assertThat(result.task().revision()).isEqualTo(3);
        assertThat(result.task().name()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample38"
            )
        );
    }

    @Test
    void checkpointsGroundedSourceChoiceBeforeAnotherProviderFailure() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample39"
            ),
            UUID.randomUUID()
        );
        var question = response("NEEDS_INPUT", "Choose source");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(question);
        conversation.create(user, initial, "auth");
        String source = UUID.randomUUID().toString();
        link(
            question,
            initial.message(),
            "GPS B",
            Map.of("sourceId", source, "sourceSelectionReply", true)
        );
        when(
            orchestrator.clarify(
                eq(user),
                eq(question.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenAnswer(call -> {
            assertThat(persisted.get().selection().sourceId()).isEqualTo(source);
            throw AiAgentFailure.PROVIDER_FAILED.because("unavailable");
        });
        var metadata = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            question.planId(),
            false
        );
        assertThatThrownBy(() ->
            conversation.clarify(user, question.planId(), "GPS B", metadata, "auth")
        ).isInstanceOf(ApplicationFailure.class);
        assertThat(persisted.get().selection().sourceId()).isEqualTo(source);
        assertThat(persisted.get().status()).isEqualTo(DashboardTaskState.Status.FAILED);
    }

    @Test
    void aGroundedRenamingOperationUpdatesTheKnownFactBeforePreparationFailure() {
        var initial = request(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample40"
            ),
            UUID.randomUUID()
        );
        var ready = response("READY", "Preview");
        when(
            orchestrator.createPlan(
                eq(user),
                anyString(),
                anyMap(),
                isNull(),
                isNull(),
                eq("auth"),
                any()
            )
        ).thenReturn(ready);
        conversation.create(user, initial, "auth");
        String answer = LanguageFixtures.text(
            "ai-agent-service-ru-fixtures",
            "DashboardTaskConversationTest.sample41"
        );
        link(ready, initial.message(), answer, Map.of());
        when(
            orchestrator.clarify(
                eq(user),
                eq(ready.planId()),
                anyString(),
                eq("auth"),
                anyMap(),
                any()
            )
        ).thenAnswer(call -> {
            Consumer<String> checkpoint = call.getArgument(5);
            checkpoint.accept(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "DashboardTaskConversationTest.sample42"
                )
            );
            return response("FAILED", "Technical preparation failed");
        });
        var metadata = new DashboardTurnMetadata(
            UUID.randomUUID(),
            initial.taskId(),
            initial.branchId(),
            1L,
            ready.planId(),
            false
        );
        var result = conversation.clarify(user, ready.planId(), answer, metadata, "auth");
        assertThat(result.task().name()).isEqualTo(
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "DashboardTaskConversationTest.sample43"
            )
        );
        assertThat(persisted.get().name().provenance()).isEqualTo(
            DashboardTaskState.Provenance.USER_EXPLICIT
        );
        assertThat(persisted.get().status()).isEqualTo(DashboardTaskState.Status.FAILED);
    }

    private void link(
        PlanResponse ready,
        String original,
        String answer,
        Map<String, Object> input
    ) {
        when(tasks.review(scope.userId(), scope.accountId(), ready.planId())).thenReturn(
            Optional.of(recorded.get())
        );
        var parent = new AgentPlan(
            ready.planId(),
            user.userId(),
            original,
            "Preview",
            "Preview",
            List.of(),
            List.of(),
            Instant.now()
        );
        var stored = new PlanStore.Stored(
            parent,
            scope.accountId(),
            1,
            "digest",
            Instant.now().plusSeconds(3600),
            ReviewedPlanStatus.READY,
            null,
            List.of()
        );
        when(clarifications.prepare(user, ready.planId(), answer, "auth")).thenReturn(
            new PlanClarifications.Continuation(stored, original, input, 1, List.of(answer))
        );
    }

    private PlanRequest request(String message, UUID requestId) {
        UUID id = UUID.randomUUID();
        return new PlanRequest(message, Map.of(), null, null, requestId, id, id, 0L, null);
    }

    private PlanResponse response(String status, String summary) {
        return new PlanResponse(
            UUID.randomUUID(),
            summary,
            "explanation",
            false,
            List.of(),
            List.of(),
            "OPENAI",
            "test",
            "test",
            null,
            null,
            false,
            1,
            "digest",
            Instant.now().plusSeconds(3600),
            PlanningStatus.valueOf(status),
            List.of(),
            PlanResponseExecutionStatus.NEEDS_INPUT,
            null,
            null,
            List.of(),
            null,
            null
        );
    }
}
