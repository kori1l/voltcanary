package com.voltcanary.aiagent.conversation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.domain.ConversationRedaction;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.dto.DashboardTurnMetadata;
import com.voltcanary.aiagent.dto.PlanRequest;
import com.voltcanary.aiagent.dto.PlanResponse;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.exception.FailureCategory;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.PlanningFailure;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.port.AssistantTraces;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DashboardTaskConversation;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AssistantConversations {

    private final ConversationStore store;
    private final DashboardTaskConversation planning;
    private final ObjectMapper mapper;
    private final AuthorizedPlanningContext contexts;
    private final AssistantTraces traces;

    public AssistantConversations(
        ConversationStore store,
        DashboardTaskConversation planning,
        ObjectMapper mapper,
        AuthorizedPlanningContext contexts,
        AssistantTraces traces
    ) {
        this.store = store;
        this.planning = planning;
        this.mapper = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.contexts = contexts;
        this.traces = traces;
    }

    public ConversationContracts.Detail detail(
        AuthenticatedUser user,
        UUID id,
        String authorization
    ) {
        var scope = contexts.scope(user, authorization);
        store.reconcile(scope, id);
        var conversation = store.get(scope, id);
        PlanResponse plan = null;
        ConversationResourceStatus resource = ConversationResourceStatus.NONE;
        if (conversation.lastPlanId() != null) {
            try {
                plan = ConversationRedaction.value(
                    planning.getPlan(user, conversation.lastPlanId(), authorization),
                    PlanResponse.class,
                    mapper
                );
                resource =
                    plan.executionStatus() == PlanResponseExecutionStatus.EXPIRED
                        ? ConversationResourceStatus.EXPIRED
                        : ConversationResourceStatus.AVAILABLE;
            } catch (ApplicationFailure unavailable) {
                resource = ConversationResourceStatus.UNAVAILABLE;
            }
        }
        return new ConversationContracts.Detail(
            conversation,
            plan,
            resource,
            store.pending(scope, id)
        );
    }

    public ConversationContracts.Detail submit(
        AuthenticatedUser user,
        UUID id,
        ConversationContracts.Submit request,
        String authorization
    ) {
        // Redact before passing to existing task/plan persistence as well as the transcript.
        var safe = ConversationRedaction.value(request, ConversationContracts.Submit.class, mapper);
        var scope = contexts.scope(user, authorization);
        var attempt = store.begin(scope, id, request, hash(request));
        if (!attempt.claimed()) return detail(user, id, authorization);
        try (
            var trace = AssistantTrace.open(traces, traces.input(scope, id, safe.requestId()));
            var turn = AssistantTrace.start("TURN", java.util.Map.of("requestId", safe.requestId()))
        ) {
            UUID parentId = safe.parentPlanId();
            // A dashboard after device setup is a new task even when an older client sends the device review as parent.
            boolean newDashboard = startsDashboard(user, safe, authorization);
            if (newDashboard) parentId = null;
            var metadata = metadata(safe, newDashboard);
            var resolved =
                parentId == null
                    ? new ConversationContinuation(store, contexts).resolve(
                          scope,
                          id,
                          safe.text(),
                          safe.context(),
                          authorization
                      )
                    : new ConversationContinuation.Resolution(safe.context(), null);
            if (resolved.question() != null) {
                store.finish(
                    scope,
                    id,
                    safe.requestId(),
                    null,
                    null,
                    resolved.question(),
                    ConversationCompletion.COMPLETED
                );
                turn.success(java.util.Map.of("planningStatus", PlanningStatus.NEEDS_INPUT.name()));
                return detail(user, id, authorization);
            }
            PlanResponse response =
                parentId != null
                    ? planning.clarify(user, parentId, safe.text(), metadata, authorization)
                    : planning.create(
                          user,
                          new PlanRequest(
                              safe.text(),
                              resolved.context(),
                              safe.providerId(),
                              safe.modelConfigId(),
                              safe.requestId(),
                              metadata.taskId(),
                              metadata.branchId(),
                              metadata.expectedTaskRevision(),
                              null
                          ),
                          authorization
                      );
            finish(scope, id, safe.requestId(), response, turn);
        } catch (RuntimeException failure) {
            // No raw exception/provider payload is stored or exposed as a transcript message.
            store.finish(
                scope,
                id,
                safe.requestId(),
                null,
                null,
                explanation(failure),
                ConversationCompletion.FAILED
            );
        }
        return detail(user, id, authorization);
    }

    /** Whether the message asks for a dashboard although it answers the review of a new device. */
    private boolean startsDashboard(
        AuthenticatedUser user,
        ConversationContracts.Submit safe,
        String authorization
    ) {
        UUID parentId = safe.parentPlanId();
        return (
            parentId != null &&
            com.voltcanary.aiagent.service.DashboardPlanningContext.recognizesDashboard(
                safe.text()
            ) &&
            planning
                .getPlan(user, parentId, authorization)
                .actions()
                .stream()
                .anyMatch(action -> AgentTool.CREATE_DEVICE.name().equals(action.tool()))
        );
    }

    private static DashboardTurnMetadata metadata(
        ConversationContracts.Submit safe,
        boolean newDashboard
    ) {
        if (newDashboard) return new DashboardTurnMetadata(
            safe.requestId(),
            safe.requestId(),
            safe.requestId(),
            0L,
            null,
            safe.automatic()
        );
        var input = safe.metadata();
        return new DashboardTurnMetadata(
            safe.requestId(),
            input == null ? null : input.taskId(),
            input == null ? null : input.branchId(),
            input == null ? null : input.expectedTaskRevision(),
            safe.parentPlanId(),
            safe.automatic()
        );
    }

    private void finish(
        AuthorizedPlanningContext.Scope scope,
        UUID id,
        UUID requestId,
        PlanResponse response,
        AssistantTrace.Step turn
    ) {
        boolean failed =
            (response.task() != null &&
                response.task().status() == DashboardTaskState.Status.FAILED) ||
            PlanningFailure.fromNotes(response.safetyNotes()).isPresent() ||
            response.planningStatus() == PlanningStatus.FAILED;
        store.finish(
            scope,
            id,
            requestId,
            response.planId(),
            response.task() == null ? null : response.task().taskId(),
            response.explanation(),
            failed ? ConversationCompletion.FAILED : ConversationCompletion.COMPLETED
        );
        if (failed) turn.failure(
            "PREPARATION_FAILED",
            java.util.Map.of("reviewId", response.planId())
        );
        else turn.success(
            java.util.Map.of(
                "reviewId",
                response.planId(),
                "planningStatus",
                response.planningStatus()
            )
        );
    }

    private static String explanation(RuntimeException failure) {
        return switch (FailureCategory.kindOf(failure).orElse(null)) {
            case
                NOT_FOUND,
                FORBIDDEN -> AssistantMessages.THE_SELECTED_DEVICE_OR_ANOTHER_RESOURCE_IS_UNAVAILABLE_SELECT.text();
            case UNAVAILABLE -> AssistantMessages.THE_DATA_SERVICE_IS_TEMPORARILY_UNAVAILABLE_YOUR_REQUEST_HAS.text();
            case null, default -> AssistantMessages.UNABLE_TO_PREPARE_A_RESPONSE.text() +
                FailureCategory.of(failure) +
                AssistantMessages.YOU_CAN_SEND_A_NEW_MESSAGE.text();
        };
    }

    private String hash(ConversationContracts.Submit request) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(request))
            );
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw AiAgentFailure.MESSAGE_PAYLOAD_INVALID.because(
                "Invalid message payload",
                failure
            );
        }
    }
}
