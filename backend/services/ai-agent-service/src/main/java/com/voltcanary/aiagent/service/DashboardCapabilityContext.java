package com.voltcanary.aiagent.service;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Bounded translation of dashboard-owned choices into task-local references. */
final class DashboardCapabilityContext {

    private static final int MAX_CONTEXT_CHOICES = 60;
    private static final int FIRST_REFERENCE_ORDINAL = 1;
    private static final int REFERENCE_NAMESPACE_RADIX = 36;
    private static final int MAX_FIELD_HINT_CHARACTERS = 12;
    private static final int SINGLE_SOURCE_DEVICE = 1;
    private static final int UNIQUE_SOURCE_MATCH = 1;

    private static final List<String> SUMMARY_FIELDS = List.of(
        "family",
        "key",
        "label",
        "valueType",
        "unit",
        "currentStatus",
        "sourceFreshness",
        "historyStatus"
    );
    private static final List<String> VIEW_FIELDS = List.of(
        "widgetType",
        "purpose",
        "visualizations",
        "reducers",
        "readiness"
    );

    private final RestClient dashboards;

    DashboardCapabilityContext(RestClient dashboards) {
        this.dashboards = dashboards;
    }

    void enrich(
        Map<String, Object> context,
        List<ResourceRef> refs,
        List<UUID> devices,
        Map<String, String> deviceRefs,
        Map<String, Object> input,
        String authorization
    ) {
        var result = load(devices, authorization);
        if (
            result == null ||
            !(result.get("snapshotId") instanceof String snapshot) ||
            !(result.get("choices") instanceof List<?> choices) ||
            choices.size() > MAX_CONTEXT_CHOICES
        ) throw AiAgentFailure.DASHBOARD_DATA_SELECTION_TOO_LARGE.because(
            "Narrow the dashboard data selection; capability catalogue unavailable or exceeds " +
                MAX_CONTEXT_CHOICES +
                " choices"
        );
        var selectedSources = sourceSelections(input, choices, deviceRefs, refs);
        var ambiguous = ambiguousChoices(result);
        selectSource(context, refs, choices, selectedSources, ambiguous);
        var sourceLabels = sourceLabels(choices);
        String namespace = Long.toUnsignedString(
            UUID.randomUUID().getLeastSignificantBits(),
            REFERENCE_NAMESPACE_RADIX
        );
        var summaries = new ArrayList<Map<String, Object>>();
        for (Object item : choices) {
            if (
                !(item instanceof Map<?, ?> choice) ||
                !(choice.get("choiceId") instanceof String id) ||
                !(choice.get("deviceId") instanceof String device) ||
                !deviceRefs.containsKey(device)
            ) {
                throw AiAgentFailure.DASHBOARD_CAPABILITIES_INVALID.because(
                    "Invalid dashboard data capability response"
                );
            }
            DashboardDataFamily family = readFamily(choice);
            String selectedSource = selectedSources.get(device);
            if (
                selectedSource != null &&
                choice.get("sourceId") != null &&
                !selectedSource.equals(choice.get("sourceId"))
            ) continue;
            if (
                selectedSource != null && family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC
            ) continue;
            boolean requiresSourceChoice = selectedSource == null && ambiguous.contains(id);
            var stable = stable(choice, sourceLabels);
            stable.put("snapshotId", snapshot);
            stable.put("deviceRef", deviceRefs.get(device));
            stable.put("requiresSourceChoice", requiresSourceChoice);
            String ref =
                "d" +
                (summaries.size() + FIRST_REFERENCE_ORDINAL) +
                "_" +
                fieldHint(choice, family) +
                "_" +
                namespace;
            refs.add(
                new ResourceRef(ref, PlanningResourceKind.DASHBOARD_DATA, id, Map.copyOf(stable))
            );
            var summary = summary(choice, stable, ref);
            refs.stream()
                .filter(
                    source ->
                        source.kind() == PlanningResourceKind.SOURCE &&
                        source.resourceId().equals(choice.get("sourceId"))
                )
                .findFirst()
                .ifPresent(source -> summary.put("sourceRef", source.ref()));
            summaries.add(Map.copyOf(summary));
        }
        context.put("dashboardDataChoices", List.copyOf(summaries));
        if (result.get("diagnostics") instanceof List<?> diagnostics) {
            context.put(
                "dashboardDataDiagnostics",
                diagnostics
                    .stream()
                    .map(item ->
                        item instanceof Map<?, ?> diagnostic
                            ? Map.of(
                                  "code",
                                  String.valueOf(diagnostic.get("code")),
                                  "message",
                                  String.valueOf(diagnostic.get("message"))
                              )
                            : Map.of("code", "UNKNOWN")
                    )
                    .toList()
            );
        }
    }

    private Map<String, Object> load(List<UUID> devices, String authorization) {
        try {
            return dashboards
                .post()
                .uri("/dashboards/composition/capabilities")
                .header("Authorization", authorization)
                .body(Map.of("deviceIds", devices, "period", "LAST_1_HOUR"))
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (RestClientResponseException failure) {
            if (
                failure.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND) ||
                failure.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN)
            ) {
                throw AiAgentFailure.DASHBOARD_DATA_NOT_FOUND.because(
                    "Selected dashboard data is unavailable"
                );
            }
            if (
                failure.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_CONTENT)
            ) throw AiAgentFailure.DASHBOARD_DATA_SELECTION_TOO_LARGE.because(
                "Narrow the dashboard data selection"
            );
            throw AiAgentFailure.DASHBOARD_CAPABILITIES_UNAVAILABLE.because(
                "Dashboard data capabilities unavailable"
            );
        } catch (RestClientException failure) {
            throw AiAgentFailure.DASHBOARD_CAPABILITIES_UNAVAILABLE.because(
                "Dashboard data capabilities unavailable"
            );
        }
    }

    /** Choices that exist for several sources of one device, so the user has to select a source. */
    private static Set<String> ambiguousChoices(Map<String, Object> result) {
        var ambiguous = new HashSet<String>();
        if (
            result.get("diagnostics") instanceof List<?> diagnostics
        ) for (Object item : diagnostics) {
            if (
                item instanceof Map<?, ?> diagnostic &&
                "AMBIGUOUS_SOURCE".equals(diagnostic.get("code")) &&
                diagnostic.get("choiceIds") instanceof List<?> ids
            ) {
                ids.forEach(id -> ambiguous.add(String.valueOf(id)));
            }
        }
        return ambiguous;
    }

    private static void selectSource(
        Map<String, Object> context,
        List<ResourceRef> refs,
        List<?> choices,
        Map<String, String> selectedSources,
        Set<String> ambiguous
    ) {
        boolean unresolved = choices
            .stream()
            .anyMatch(
                item ->
                    item instanceof Map<?, ?> choice &&
                    ambiguous.contains(String.valueOf(choice.get("choiceId"))) &&
                    !selectedSources.containsKey(String.valueOf(choice.get("deviceId")))
            );
        if (!unresolved && !selectedSources.isEmpty()) for (var ref : refs)
            if (
                ref.kind() == PlanningResourceKind.SOURCE &&
                selectedSources.containsValue(ref.resourceId())
            ) {
                context.put("selectedDashboardSourceRef", ref.ref());
                break;
            }
    }

    private static Map<String, String> sourceLabels(List<?> choices) {
        var sourceLabels = new LinkedHashMap<String, String>();
        for (Object item : choices)
            if (
                item instanceof Map<?, ?> choice &&
                choice.get("sourceId") instanceof String sourceId
            ) {
                sourceLabels.computeIfAbsent(
                    sourceId,
                    ignored ->
                        AssistantMessages.SOURCE.text() +
                        (sourceLabels.size() + FIRST_REFERENCE_ORDINAL)
                );
            }
        return sourceLabels;
    }

    /** The full choice kept on the server for the reference; the model sees only its summary. */
    private static Map<String, Object> stable(Map<?, ?> choice, Map<String, String> sourceLabels) {
        var stable = new LinkedHashMap<String, Object>();
        choice.forEach((key, value) -> {
            if (key instanceof String text && value != null) stable.put(text, value);
        });
        if (choice.get("sourceId") instanceof String sourceId) stable.put(
            "sourceChoiceLabel",
            sourceLabels.get(sourceId)
        );
        return stable;
    }

    private static Map<String, Object> summary(
        Map<?, ?> choice,
        Map<String, Object> stable,
        String ref
    ) {
        var summary = new LinkedHashMap<String, Object>();
        summary.put("dataRef", ref);
        summary.put("deviceRef", stable.get("deviceRef"));
        summary.put("requiresSourceChoice", stable.get("requiresSourceChoice"));
        if (choice.get("externalSourceId") != null) summary.put(
            "sourceLabel",
            choice.get("externalSourceId")
        );
        if (stable.get("sourceChoiceLabel") != null) summary.put(
            "sourceChoiceLabel",
            stable.get("sourceChoiceLabel")
        );
        copy(choice, summary, SUMMARY_FIELDS);
        if (choice.get("views") instanceof List<?> views) summary.put(
            "views",
            views
                .stream()
                .map(item -> {
                    var compact = new LinkedHashMap<String, Object>();
                    if (item instanceof Map<?, ?> view) copy(view, compact, VIEW_FIELDS);
                    return Map.copyOf(compact);
                })
                .toList()
        );
        return summary;
    }

    private static void copy(Map<?, ?> source, Map<String, Object> target, List<String> fields) {
        for (String field : fields) {
            if (source.get(field) != null) target.put(field, source.get(field));
        }
    }

    static DashboardDataFamily readFamily(Map<?, ?> choice) {
        if (choice.get("family") instanceof String value) {
            try {
                return DashboardDataFamily.valueOf(value);
            } catch (IllegalArgumentException invalid) {
                throw AiAgentFailure.DASHBOARD_CAPABILITIES_INVALID.because(
                    "Invalid dashboard data family response"
                );
            }
        }
        throw AiAgentFailure.DASHBOARD_CAPABILITIES_INVALID.because(
            "Dashboard data family response is missing"
        );
    }

    private String fieldHint(Map<?, ?> choice, DashboardDataFamily family) {
        Object key = choice.get("key");
        String hint = "coordinates".equals(choice.get("valueType")) ? "position" : "data";
        if (key instanceof String text) hint = text.replaceFirst("^transport\\.", "");
        hint = hint.replaceAll("[^A-Za-z0-9_]", "_");
        String kind = family == DashboardDataFamily.REGISTERED_NUMERIC_METRIC ? "metric" : "field";
        return (
            (hint.isEmpty()
                ? "data"
                : hint.substring(0, Math.min(MAX_FIELD_HINT_CHARACTERS, hint.length()))) +
            "_" +
            kind
        );
    }

    private Map<String, String> sourceSelections(
        Map<String, Object> input,
        List<?> choices,
        Map<String, String> devices,
        List<ResourceRef> refs
    ) {
        var preferences = new LinkedHashMap<String, String>();
        if (input.get("sourceSelections") instanceof Map<?, ?> sources) sources.forEach(
            (device, source) -> {
                if (
                    !(device instanceof String id) ||
                    !devices.containsKey(id) ||
                    !(source instanceof String value)
                ) {
                    throw AiAgentFailure.SOURCE_SELECTION_INVALID.because(
                        "Source selections must belong to selected devices"
                    );
                }
                preferences.put(id, value);
            }
        );
        if (preferences.isEmpty() && input.get("sourceId") instanceof String source) {
            if (
                devices.size() != SINGLE_SOURCE_DEVICE
            ) throw AiAgentFailure.SOURCE_SELECTION_INVALID.because(
                "Specify sourceSelections separately for each selected device"
            );
            preferences.put(devices.keySet().iterator().next(), source);
        }
        var resolved = new LinkedHashMap<String, String>();
        preferences.forEach((device, source) -> {
            // An enabled source can be owned by this device before it exposes any fields.
            if (
                refs
                    .stream()
                    .anyMatch(
                        ref ->
                            ref.kind() == PlanningResourceKind.SOURCE &&
                            source.equals(ref.resourceId()) &&
                            device.equals(ref.summary().get("deviceId"))
                    )
            ) {
                resolved.put(device, source);
                return;
            }
            var matches = choices
                .stream()
                .filter(
                    item ->
                        item instanceof Map<?, ?> choice &&
                        device.equals(choice.get("deviceId")) &&
                        choice.get("sourceId") != null &&
                        (source.equals(choice.get("sourceId")) ||
                            source.equals(choice.get("externalSourceId")))
                )
                .map(item -> String.valueOf(((Map<?, ?>) item).get("sourceId")))
                .distinct()
                .toList();
            if (
                matches.size() != UNIQUE_SOURCE_MATCH
            ) throw AiAgentFailure.SOURCE_NOT_FOUND.because(
                "Selected dashboard source is unavailable or ambiguous"
            );
            resolved.put(device, matches.getFirst());
        });
        return Map.copyOf(resolved);
    }
}
