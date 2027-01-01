package com.voltcanary.aiagent.orchestration.context;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ContextCompleteness;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageKind;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageRole;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.RequestSizePrecision;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The dialogue part of a model request and the byte limit that decides how much history it carries. */
public final class DialogueContext {

    private static final int SIZE_FIXED_POINT_ITERATIONS = 8;
    private static final int MIN_REQUEST_BYTES = 256;
    private static final int MAX_RESOURCE_EVENTS = 24;

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final IntentPlanStore plans;
    private final ContextSources.History history;
    private final ContextLoading loading;
    private final int maxRequestBytes;

    public DialogueContext(
        ObjectMapper mapper,
        ProtocolValidator validator,
        IntentPlanStore plans,
        ContextSources.History history,
        ContextLoading loading,
        int maxRequestBytes
    ) {
        if (maxRequestBytes < MIN_REQUEST_BYTES || maxRequestBytes > ProtocolValidator.MAX_BYTES) {
            throw new IllegalArgumentException("CONTEXT_LIMIT_INVALID");
        }
        this.mapper = mapper;
        this.validator = validator;
        this.plans = plans;
        this.history = history;
        this.loading = loading;
        this.maxRequestBytes = maxRequestBytes;
    }

    AssistantProtocol.Dialogue dialogue(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        String stepId
    ) {
        var state = input.state();
        long through = history.through(session, state.conversationId());
        var required = sourceMessages(input);
        var pending =
            input.token().answeredQuestion() == null
                ? state.pendingQuestion()
                : input.token().answeredQuestion();
        if (pending != null) {
            required.add(pending.assistantMessageId());
        }
        var events = plans.resources(
            session.owner(),
            state.conversationId(),
            0,
            MAX_RESOURCE_EVENTS + 1
        );
        if (events.size() > MAX_RESOURCE_EVENTS) {
            throw IntentPlans.reject("RESOURCE_CONTEXT_REQUIRES_NARROWING");
        }
        events.forEach(event -> required.add(event.sourceMessageId().toString()));
        // The current raw input is already mandatory at the request root; dialogue contains actual prior messages.
        required.remove(input.currentMessage().messageId().toString());
        var messages = messages(input, session, through, required);
        long omitted =
            history.count(session, state.conversationId(), through) - messages.size() - 1;
        var chronological = chronological(messages, pending);
        var resourceEvents = events.stream().map(DialogueContext::resourceEvent).toList();
        String cursor =
            omitted == 0
                ? null
                : loading.historyCursor(
                      input,
                      session,
                      stepId,
                      mapper.createObjectNode().put("limit", HistoryPagePolicy.DEFAULT_MESSAGES),
                      through
                  );
        return new AssistantProtocol.Dialogue(
            chronological,
            pending,
            state.focus(),
            resourceEvents,
            omitted == 0 ? ContextCompleteness.COMPLETE : ContextCompleteness.PARTIAL,
            omitted,
            cursor
        );
    }

    /** Messages that state a goal or a fact stay in the request whatever its size limit is. */
    private static Set<String> sourceMessages(IntentPlans.ModelInput input) {
        var state = input.state();
        var required = new LinkedHashSet<String>();
        required.add(input.currentMessage().messageId().toString());
        state.goals().forEach(goal -> required.add(goal.sourceMessageId()));
        state.facts().forEach(fact -> {
            if (fact.fact().sourceMessageId() != null) {
                required.add(fact.fact().sourceMessageId());
            }
        });
        return required;
    }

    private Map<String, AssistantProtocol.DialogueMessagesItem> messages(
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        long through,
        Set<String> required
    ) {
        var state = input.state();
        var messages = new LinkedHashMap<String, AssistantProtocol.DialogueMessagesItem>();
        history
            .required(session, state.conversationId(), through, required)
            .forEach(message -> messages.put(message.messageId(), message));
        for (var goal : state.goals()) {
            if (
                !(goal.disposition() == GoalDisposition.PENDING) ||
                input.currentMessage().messageId().toString().equals(goal.sourceMessageId())
            ) {
                continue;
            }
            var source = messages.get(goal.sourceMessageId());
            if (source == null || source.role() != DialogueMessageRole.USER) {
                throw IntentPlans.reject("PENDING_GOAL_SOURCE_UNAVAILABLE");
            }
        }
        if (messages.size() > DialogueProjectionLimits.MAX_MANDATORY_MESSAGES) {
            throw IntentPlans.reject("MANDATORY_DIALOGUE_REQUIRES_NARROWING");
        }
        var candidates = history.recent(
            session,
            state.conversationId(),
            through,
            DialogueProjectionLimits.MESSAGE_CANDIDATES
        );
        for (var message : preferred(candidates)) {
            if (
                messages.size() < DialogueProjectionLimits.MAX_VISIBLE_MESSAGES &&
                !message.messageId().equals(input.currentMessage().messageId().toString())
            ) {
                messages.putIfAbsent(message.messageId(), message);
            }
        }
        return messages;
    }

    /** The latest messages come first, then what the user said earlier, then earlier replies. */
    private static List<AssistantProtocol.DialogueMessagesItem> preferred(
        List<AssistantProtocol.DialogueMessagesItem> candidates
    ) {
        var latest = candidates.stream().limit(DialogueProjectionLimits.LATEST_MESSAGES).toList();
        var earlier = candidates.stream().skip(DialogueProjectionLimits.LATEST_MESSAGES).toList();
        var preferred = new ArrayList<>(latest);
        earlier.stream().filter(DialogueContext::fromUser).forEach(preferred::add);
        earlier
            .stream()
            .filter(message -> !fromUser(message))
            .forEach(preferred::add);
        return preferred;
    }

    private static boolean fromUser(AssistantProtocol.DialogueMessagesItem message) {
        return message.role() == DialogueMessageRole.USER;
    }

    private static List<AssistantProtocol.DialogueMessagesItem> chronological(
        Map<String, AssistantProtocol.DialogueMessagesItem> messages,
        AssistantProtocol.PendingQuestion pending
    ) {
        return messages
            .values()
            .stream()
            .sorted(Comparator.comparingLong(AssistantProtocol.DialogueMessagesItem::sequence))
            .map(message ->
                pending != null && message.messageId().equals(pending.assistantMessageId())
                    ? new AssistantProtocol.DialogueMessagesItem(
                          message.messageId(),
                          message.sequence(),
                          message.role(),
                          DialogueMessageKind.QUESTION,
                          message.text(),
                          pending.stepId(),
                          message.reviewId(),
                          pending.questionId()
                      )
                    : message
            )
            .toList();
    }

    private static AssistantProtocol.DialogueResourceEventsItem resourceEvent(
        IntentPlans.ResourceEvent event
    ) {
        return new AssistantProtocol.DialogueResourceEventsItem(
            "resource:" + event.sequence(),
            event.sequence(),
            event.sourceMessageId().toString(),
            event.intentId(),
            event.stepId(),
            List.of(event.factId()),
            event.output().reviewId().toString(),
            StepStatus.SUCCEEDED.name(),
            event.intentId() + ": " + event.factId()
        );
    }

    void size(ObjectNode request) {
        var context = request.withObject("/context");
        var size = context.withObject("/size");
        // Fixed point includes the size metadata itself. UTF-8 bytes/token is conservative; A2 measures the entire provider body again.
        for (int i = 0; i < SIZE_FIXED_POINT_ITERATIONS; i++) {
            long bytes = request.toString().getBytes(StandardCharsets.UTF_8).length;
            if (size.path("utf8Bytes").asLong() == bytes) {
                break;
            }
            size.put("utf8Bytes", bytes)
                .put("inputTokens", bytes)
                .put("estimate", RequestSizePrecision.ESTIMATED.name());
        }
    }

    void fit(
        ObjectNode request,
        IntentPlans.ModelInput input,
        OrchestrationPorts.Session session,
        String stepId,
        long skillLimit
    ) {
        long limit = Math.min(maxRequestBytes, skillLimit);
        boolean planner = request.path("kind").asText().equals("planner.request");
        var dialogue = (ObjectNode) (
            planner ? request.path("dialogue") : request.at("/context/dialogue")
        );
        var required = sourceMessages(input);
        if (dialogue.hasNonNull("pendingQuestion")) {
            required.add(dialogue.at("/pendingQuestion/assistantMessageId").asText());
        }
        dialogue
            .path("resourceEvents")
            .forEach(event -> required.add(event.path("sourceMessageId").asText()));
        var messages = dialogue.withArray("messages");
        while (request.toString().getBytes(StandardCharsets.UTF_8).length > limit) {
            int remove = -1;
            for (int index = 0; index < messages.size(); index++) {
                if (!required.contains(messages.get(index).path("messageId").asText())) {
                    remove = index;
                    break;
                }
            }
            if (remove < 0) {
                throw IntentPlans.reject("CONTEXT_INSUFFICIENT_REQUIRES_NARROWING");
            }
            messages.remove(remove);
            dialogue
                .put("historyCompleteness", ContextCompleteness.PARTIAL.name())
                .put("omittedMessageCount", dialogue.path("omittedMessageCount").asLong() + 1);
            if (!dialogue.hasNonNull("historyCursor")) {
                dialogue.put(
                    "historyCursor",
                    loading.historyCursor(
                        input,
                        session,
                        stepId,
                        mapper.createObjectNode().put("limit", HistoryPagePolicy.DEFAULT_MESSAGES),
                        history.through(session, input.state().conversationId())
                    )
                );
            }
            if (!planner) {
                var context = request
                    .withObject("/context")
                    .put("completeness", ContextCompleteness.PARTIAL.name());
                if (!context.withArray("omittedSections").toString().contains("dialogue.history")) {
                    context.withArray("omittedSections").add("dialogue.history");
                }
                size(request);
            }
        }
    }

    void requireBounded(JsonNode request) {
        validator.parse(request.toString());
        if (request.toString().getBytes(StandardCharsets.UTF_8).length > maxRequestBytes) {
            throw IntentPlans.reject("CONTEXT_INSUFFICIENT_REQUIRES_NARROWING");
        }
    }
}
