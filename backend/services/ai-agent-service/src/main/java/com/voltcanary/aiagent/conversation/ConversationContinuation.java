package com.voltcanary.aiagent.conversation;

import com.voltcanary.aiagent.i18n.AssistantLanguage;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.ParameterOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DashboardPlanningContext;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Ground new dashboard tasks before catalogue/model work; never reuse device task intent. */
@RequiredArgsConstructor
public final class ConversationContinuation {

    public record Resolution(Map<String, Object> context, String question) {}

    private final ConversationStore store;
    private final AuthorizedPlanningContext contexts;

    public Resolution resolve(
        AuthorizedPlanningContext.Scope scope,
        UUID conversationId,
        String message,
        Map<String, Object> input,
        String authorization
    ) {
        var values = new LinkedHashMap<String, Object>(input == null ? Map.of() : input);
        if (!DashboardPlanningContext.recognizesDashboard(message)) {
            return new Resolution(Map.copyOf(values), null);
        }
        // Server provenance is never accepted from the browser.
        values.remove("conversationSelection");
        if (
            values.get("deviceId") != null ||
            (values.get("deviceIds") instanceof List<?> ids && !ids.isEmpty())
        ) {
            AssistantTrace.event(
                "REFERENT",
                TraceStatus.SUCCEEDED,
                "USER_SELECTION",
                Map.of("origin", ParameterOrigin.USER_EXPLICIT.name())
            );
            return new Resolution(Map.copyOf(values), null);
        }
        boolean referring = message.matches(AssistantLanguage.PATTERN_DEVICE_PRONOUN.value());
        var candidates = candidates(store.resources(scope, conversationId), message, referring);
        if (candidates.isEmpty() && !referring) {
            return new Resolution(Map.copyOf(values), null);
        }
        if (candidates.size() != 1) {
            AssistantTrace.event(
                "REFERENT",
                TraceStatus.NEEDS_INPUT,
                "DEVICE_SELECTION_REQUIRED",
                Map.of("choices", candidates)
            );
            return new Resolution(Map.copyOf(values), question(candidates));
        }
        var resource = candidates.getFirst();
        // Deleted/inaccessible devices fail here; never fall back to an older device or fleet catalogue.
        contexts.revalidate(
            List.of(
                new AuthorizedPlanningContext.ResourceRef(
                    "conversation-device",
                    PlanningResourceKind.DEVICE,
                    resource.deviceId().toString(),
                    Map.of()
                )
            ),
            authorization
        );
        values.put("deviceIds", List.of(resource.deviceId().toString()));
        if (resource.sourceId() != null) {
            values.put(
                "sourceSelections",
                Map.of(resource.deviceId().toString(), resource.sourceId())
            );
        }
        values.put(
            "conversationSelection",
            Map.of(
                "origin",
                "CONFIRMED_EXECUTION",
                "reviewId",
                resource.reviewId().toString(),
                "actionId",
                resource.actionId().toString(),
                "conversationId",
                conversationId.toString()
            )
        );
        AssistantTrace.event(
            "REFERENT",
            TraceStatus.SUCCEEDED,
            "CONFIRMED_EXECUTION",
            Map.of("resource", resource)
        );
        return new Resolution(Map.copyOf(values), null);
    }

    /** Devices named in the message, or for a pronoun the devices of the latest confirmation. */
    private static List<ConversationResource> candidates(
        List<ConversationResource> resources,
        String message,
        boolean referring
    ) {
        String lower = message.toLowerCase(Locale.ROOT);
        var named = resources
            .stream()
            .filter(resource -> lower.contains(resource.name().toLowerCase(Locale.ROOT)))
            .collect(
                Collectors.toMap(
                    ConversationResource::deviceId,
                    value -> value,
                    (first, next) -> first,
                    LinkedHashMap::new
                )
            );
        if (!named.isEmpty()) {
            return List.copyOf(named.values());
        }
        if (!referring || resources.isEmpty()) {
            return List.of();
        }
        long latest = resources.getFirst().messageRevision();
        return resources
            .stream()
            .filter(resource -> resource.messageRevision() == latest)
            .toList();
    }

    private static String question(List<ConversationResource> candidates) {
        return candidates.isEmpty()
            ? AssistantMessages.WHICH_DEVICE_SHOULD_THIS_DASHBOARD_USE_SELECT_A_DEVICE.text()
            : AssistantMessages.WHICH_DEVICE_SHOULD_THIS_DASHBOARD_USE.text() +
                  String.join(", ", candidates.stream().map(ConversationResource::name).toList()) +
                  "?";
    }
}
