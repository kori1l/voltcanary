package com.voltcanary.aiagent.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PlanningContextRead;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.json.StableOrder;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.DeviceIntegration;
import com.voltcanary.aiagent.port.TraceStatus;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class AuthorizedPlanningContext {

    private static final int MAX_CATALOGUE_CHOICES = 100;
    private static final int MAX_RESOURCE_LABEL_CHARACTERS = 255;
    private static final int DUPLICATE_NAME_SEARCH_LIMIT = 100;
    private static final int MAX_EXISTING_DEVICE_OPTIONS = 5;
    private static final String DEVICE_IDENTITY_LOOKUP_UNAVAILABLE =
        "DEVICE_IDENTITY_LOOKUP_UNAVAILABLE";
    private static final String DASHBOARD_RESOURCE_PATH = "/dashboards/";
    /** The owner's wire permission for changing a draft. */
    private static final String DASHBOARD_EDIT_PERMISSION = "edit";
    private static final List<PlanningResourceKind> SELECTABLE_RESOURCE_KINDS = List.of(
        PlanningResourceKind.DEVICE,
        PlanningResourceKind.LOCATION,
        PlanningResourceKind.ALERT,
        PlanningResourceKind.RULE
    );

    public record ResourceRef(
        String ref,
        PlanningResourceKind kind,
        String resourceId,
        Map<String, Object> summary
    ) {
        public ResourceRef {
            Objects.requireNonNull(kind, "Resource kind is required");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AccountScopeSnapshot(UUID id, UUID userId, AccountStatus status) {}

    public record Scope(UUID userId, UUID accountId) {}

    public record Prepared(Scope scope, Map<String, Object> context, List<ResourceRef> refs) {}

    private final RestClient devices;
    private final RestClient alerts;
    private final RestClient dashboards;
    private final PlanningInputGuard guard;
    private final ObjectMapper mapper;
    private final AiAgentProperties properties;
    private final boolean hslInstalled;

    public AuthorizedPlanningContext(
        AiAgentProperties properties,
        RestClient.Builder builder,
        PlanningInputGuard guard,
        List<DeviceIntegration> integrations,
        ObjectMapper mapper
    ) {
        this.mapper = mapper;
        devices = builder.clone().baseUrl(properties.getServices().getDeviceBaseUrl()).build();
        alerts = builder.clone().baseUrl(properties.getServices().getAlertBaseUrl()).build();
        dashboards = builder
            .clone()
            .baseUrl(properties.getServices().getDashboardBaseUrl())
            .build();
        this.guard = guard;
        this.properties = properties;
        this.hslInstalled = integrations
            .stream()
            .anyMatch(integration -> HslReviewTarget.PROVIDER.equals(integration.provider()));
    }

    public boolean hslSourceAvailable() {
        return hslInstalled && properties.isDeviceSetupEnabled();
    }

    Optional<ExplicitDashboardLookup> dashboardLookup(String message, String authorization) {
        return ExplicitDashboardLookup.referenceIn(message).flatMap(id -> {
            try {
                var dashboard = PlanningContextRead.read(
                    dashboards,
                    DASHBOARD_RESOURCE_PATH + id,
                    authorization,
                    false
                );
                if (
                    dashboard != null &&
                    id.toString().equals(dashboard.at("/dashboard/id").asText())
                ) {
                    boolean editable = StreamSupport.stream(
                        dashboard.path("permissions").spliterator(),
                        false
                    ).anyMatch(permission -> DASHBOARD_EDIT_PERMISSION.equals(permission.asText()));
                    return Optional.of(
                        new ExplicitDashboardLookup(
                            id,
                            editable
                                ? ExplicitDashboardLookup.Outcome.AVAILABLE
                                : ExplicitDashboardLookup.Outcome.READ_ONLY,
                            dashboard.at("/dashboard/name").asText(id.toString())
                        )
                    );
                }
                return Optional.of(
                    ExplicitDashboardLookup.missing(id, ExplicitDashboardLookup.Outcome.UNVERIFIED)
                );
            } catch (ApplicationFailure failure) {
                var outcome =
                    failure.kind() == FailureKind.NOT_FOUND
                        ? ExplicitDashboardLookup.Outcome.UNAVAILABLE
                        : ExplicitDashboardLookup.Outcome.UNVERIFIED;
                return Optional.of(ExplicitDashboardLookup.missing(id, outcome));
            }
        });
    }

    public Scope scope(AuthenticatedUser user, String authorization) {
        UUID selected = OrganizationSelection.current();
        if (selected != null) {
            var organization = PlanningContextRead.read(
                devices,
                "/workspaces/" + selected + "/resource-accounts/organization",
                authorization,
                false
            );
            if (
                organization == null ||
                !selected.toString().equals(organization.at("/membership/workspaceId").asText()) ||
                !user.userId().toString().equals(organization.at("/membership/userId").asText())
            ) {
                throw AiAgentFailure.ORGANIZATION_ACCESS_DENIED.because(
                    "Active organization membership required"
                );
            }
            return new Scope(
                user.userId(),
                UUID.fromString(organization.path("accountId").asText())
            );
        }
        AccountScopeSnapshot account = PlanningContextRead.read(
            devices,
            "/accounts/current/scope",
            authorization,
            true,
            AccountScopeSnapshot.class
        );
        if (
            account == null ||
            !user.userId().equals(account.userId()) ||
            account.status() != AccountStatus.ACTIVE
        ) {
            throw AiAgentFailure.ACTIVE_ACCOUNT_REQUIRED.because("Active owned account required");
        }
        if (account.id() == null) {
            throw AiAgentFailure.ACCOUNT_SCOPE_UNAVAILABLE.because(
                "Account scope snapshot unavailable"
            );
        }
        return new Scope(user.userId(), account.id());
    }

    public Prepared prepare(
        AuthenticatedUser user,
        String authorization,
        String message,
        Map<String, Object> supplied
    ) {
        guard.validate(message, supplied);
        Scope scope = scope(user, authorization);
        Map<String, Object> context = new LinkedHashMap<>();
        List<ResourceRef> refs = new ArrayList<>();
        Map<String, Object> input = supplied == null ? Map.of() : supplied;
        copyScalars(input, context);
        for (PlanningResourceKind kind : SELECTABLE_RESOURCE_KINDS) {
            select(kind, input, context, refs, authorization);
        }
        // Candidate summaries are fetched through the caller's domain APIs, never taken from browser names.
        context.put(
            "deviceTypes",
            catalogue(
                read(devices, "/device-types", authorization),
                PlanningResourceKind.TYPE,
                "code",
                refs
            )
        );
        context.put(
            "locations",
            catalogue(
                read(devices, "/locations", authorization),
                PlanningResourceKind.LOCATION,
                "id",
                refs
            )
        );
        guard.inspect(context);
        AssistantTrace.event(
            "CONTEXT",
            TraceStatus.SUCCEEDED,
            null,
            Map.of(
                "selectedResources",
                refs,
                "selectedDeviceId",
                String.valueOf(input.get("deviceId")),
                "contextFields",
                context.keySet()
            )
        );
        return new Prepared(scope, Map.copyOf(context), List.copyOf(refs));
    }

    private void copyScalars(Map<String, Object> input, Map<String, Object> context) {
        if (input.get("originalDeviceRequest") instanceof String original) {
            context.put("originalDeviceRequest", original);
        }
        if (hslSourceAvailable()) {
            context.put("deviceSetupCapabilities", List.of(HslReviewTarget.PROVIDER));
        }
        for (String key : Set.of(
            "name",
            "type",
            "manufacturer",
            "model",
            "profile",
            "protocol",
            "preset",
            "sourceType",
            "externalId",
            "sourceId",
            "metric",
            "from",
            "to",
            "yamlConfig",
            "startImmediately",
            "priorAssistantQuestion"
        )) {
            Object value = input.get(key);
            if (value instanceof String || value instanceof Boolean || value instanceof Number) {
                context.put(key, value);
            }
        }
        if (input.get("clarificationAnswers") instanceof List<?> answers) {
            context.put("clarificationAnswers", List.copyOf(answers));
        }
    }

    private void select(
        PlanningResourceKind kind,
        Map<String, Object> input,
        Map<String, Object> context,
        List<ResourceRef> refs,
        String authorization
    ) {
        Object candidate = input.get(kind.wireValue() + "Id");
        if (candidate == null) {
            return;
        }
        UUID id;
        try {
            id = UUID.fromString(candidate.toString());
        } catch (IllegalArgumentException invalid) {
            throw AiAgentFailure.RESOURCE_SELECTION_INVALID.because("Invalid resource selection");
        }
        JsonNode resource = read(
            resourceClient(kind),
            resourcePath(kind, id.toString()),
            authorization
        );
        Map<String, Object> summary = summary(resource);
        ResourceRef ref = new ResourceRef(
            UUID.randomUUID().toString(),
            kind,
            id.toString(),
            summary
        );
        refs.add(ref);
        context.put(kind.wireValue() + "Id", id.toString());
        context.put(
            kind.wireValue(),
            Map.of("ref", ref.ref(), "name", summary.getOrDefault("name", ""))
        );
    }

    public void revalidate(List<ResourceRef> refs, String authorization) {
        JsonNode widgetTypes = null;
        var checkedPaths = new HashSet<String>();
        for (ResourceRef ref : refs) {
            switch (ref.kind()) {
                case TYPE, TEMPLATE, METRIC -> {
                }
                case WIDGET_DESCRIPTOR -> {
                    if (widgetTypes == null) {
                        widgetTypes = read(
                            dashboards,
                            "/dashboards/composition/widget-types",
                            authorization
                        );
                    }
                    requireDescriptor(ref, widgetTypes);
                    continue;
                }
                case DASHBOARD_DATA -> {
                    Object device = ref.summary().get("deviceId");
                    if (device == null) {
                        throw AiAgentFailure.DASHBOARD_DATA_NOT_FOUND.because(
                            "Dashboard data selection unavailable"
                        );
                    }
                    readOnce(devices, "/devices/" + device, authorization, checkedPaths);
                    if (ref.summary().get("sourceId") != null) {
                        readOnce(
                            devices,
                            "/devices/" + device + "/data-sources/" + ref.summary().get("sourceId"),
                            authorization,
                            checkedPaths
                        );
                    }
                    continue;
                }
                case SOURCE -> {
                    readOnce(
                        devices,
                        "/devices/" +
                            ref.summary().get("deviceId") +
                            "/data-sources/" +
                            ref.resourceId(),
                        authorization,
                        checkedPaths
                    );
                    continue;
                }
                case DASHBOARD -> {
                    readOnce(
                        dashboards,
                        "/dashboards/" + ref.resourceId(),
                        authorization,
                        checkedPaths
                    );
                    continue;
                }
                case DATASET -> {
                    readOnce(
                        devices,
                        "/data/datasets/" + UUID.fromString(ref.resourceId()),
                        authorization,
                        checkedPaths
                    );
                    continue;
                }
                case NATIVE_REVIEW -> {
                    requireNativeReview(ref, authorization);
                    continue;
                }
                case DEVICE, LOCATION, ALERT, RULE -> readOnce(
                    resourceClient(ref.kind()),
                    resourcePath(ref.kind(), ref.resourceId()),
                    authorization,
                    checkedPaths
                );
            }
        }
    }

    private void requireDescriptor(ResourceRef ref, JsonNode widgetTypes) {
        JsonNode descriptor = null;
        if (widgetTypes != null && widgetTypes.isArray()) {
            for (JsonNode candidate : widgetTypes) {
                if (ref.resourceId().equals(candidate.path("type").asText())) {
                    descriptor = candidate;
                }
            }
        }
        if (descriptor == null) {
            throw AiAgentFailure.WIDGET_DESCRIPTOR_CHANGED.because("Widget descriptor unavailable");
        }
        JsonNode settings = descriptor.path("capabilities").path("settings");
        Object reviewed = ref.summary().get("settings");
        if (
            reviewed == null ? settings.isArray() : !settings.equals(mapper.valueToTree(reviewed))
        ) {
            throw AiAgentFailure.WIDGET_DESCRIPTOR_CHANGED.because("Widget descriptor changed");
        }
    }

    private void requireNativeReview(ResourceRef ref, String authorization) {
        var value = read(
            devices,
            "/data/reviews/" + UUID.fromString(ref.resourceId()),
            authorization
        );
        if (
            !ref.resourceId().equals(value.path("reviewId").asText()) ||
            !String.valueOf(ref.summary().get("reviewDigest")).equals(
                value.path("reviewDigest").asText()
            ) ||
            !String.valueOf(ref.summary().get("revision")).equals(
                value.path("revision").asText()
            ) ||
            !String.valueOf(ref.summary().get("datasetId")).equals(
                value.path("resourceId").asText()
            ) ||
            !String.valueOf(ref.summary().get("receiptId")).equals(value.path("receiptId").asText())
        ) {
            throw AiAgentFailure.NATIVE_REVIEW_CHANGED.because("Native owner review changed");
        }
    }

    private RestClient resourceClient(PlanningResourceKind kind) {
        return switch (kind) {
            case DEVICE, LOCATION -> devices;
            case ALERT, RULE -> alerts;
            case
                TYPE,
                TEMPLATE,
                METRIC,
                WIDGET_DESCRIPTOR,
                DASHBOARD_DATA,
                SOURCE,
                DASHBOARD,
                DATASET,
                NATIVE_REVIEW -> throw new IllegalArgumentException(
                "Resource requires a dedicated access policy: " + kind.wireValue()
            );
        };
    }

    private String resourcePath(PlanningResourceKind kind, String id) {
        String collection = switch (kind) {
            case DEVICE -> "/devices/";
            case LOCATION -> "/locations/";
            case ALERT -> "/alerts/";
            case RULE -> "/alert-rules/";
            case
                TYPE,
                TEMPLATE,
                METRIC,
                WIDGET_DESCRIPTOR,
                DASHBOARD_DATA,
                SOURCE,
                DASHBOARD,
                DATASET,
                NATIVE_REVIEW -> throw new IllegalArgumentException(
                "Resource requires a dedicated access path: " + kind.wireValue()
            );
        };
        return collection + id;
    }

    private void readOnce(
        RestClient client,
        String path,
        String authorization,
        Set<String> checkedPaths
    ) {
        if (checkedPaths.add(path)) {
            read(client, path, authorization);
        }
    }

    public boolean hasDeviceName(String name, String authorization) {
        JsonNode matches;
        try {
            matches = devices
                .get()
                .uri(uri ->
                    uri
                        .path("/devices")
                        .queryParam("search", name)
                        .queryParam("limit", DUPLICATE_NAME_SEARCH_LIMIT)
                        .build()
                )
                .header("Authorization", authorization)
                .retrieve()
                .body(JsonNode.class);
        } catch (RestClientException failure) {
            throw AiAgentFailure.DEVICE_CATALOGUE_UNAVAILABLE.because(
                "Duplicate-name review unavailable"
            );
        }
        if (matches == null || !matches.isArray()) {
            throw AiAgentFailure.DEVICE_CATALOGUE_UNAVAILABLE.because(
                "Device catalogue unavailable"
            );
        }
        for (JsonNode device : matches) {
            if (name.equalsIgnoreCase(device.path("name").asText())) {
                return true;
            }
        }
        return false;
    }

    public List<AssistantProtocol.ExistingDevice> existingDevices(
        String name,
        String deviceType,
        String authorization
    ) {
        var found = new ArrayList<AssistantProtocol.ExistingDevice>();
        int offset = 0;
        try {
            while (found.size() < MAX_EXISTING_DEVICE_OPTIONS) {
                int pageOffset = offset;
                var page = devices
                    .get()
                    .uri(uri ->
                        uri
                            .path("/devices")
                            .queryParam("search", "{name}")
                            .queryParam("type", "{type}")
                            .queryParam("limit", DUPLICATE_NAME_SEARCH_LIMIT)
                            .queryParam("offset", pageOffset)
                            .build(name, deviceType)
                    )
                    .header("Authorization", authorization)
                    .retrieve()
                    .body(JsonNode.class);
                requireDeviceMatches(page);
                for (var device : page) {
                    if (
                        name.strip().equalsIgnoreCase(device.path("name").asText().strip()) &&
                        deviceType.equals(device.path("type").asText()) &&
                        DeviceStatus.valueOf(device.path("status").asText()) !=
                            DeviceStatus.DECOMMISSIONED
                    ) {
                        found.add(existingDevice(device, "id", "name"));
                        if (found.size() == MAX_EXISTING_DEVICE_OPTIONS) {
                            return List.copyOf(found);
                        }
                    }
                }
                if (page.size() < DUPLICATE_NAME_SEARCH_LIMIT) {
                    break;
                }
                offset += DUPLICATE_NAME_SEARCH_LIMIT;
            }
        } catch (RestClientException | IllegalArgumentException failure) {
            throw unavailableDeviceLookup();
        }
        return List.copyOf(found);
    }

    List<AssistantProtocol.ExistingDevice> existingDevices(
        HslReviewTarget target,
        String authorization
    ) {
        try (
            var lookup = AssistantTrace.start(
                "CONTEXT_READ",
                Map.of("path", "/devices/data-source-matches")
            )
        ) {
            var page = devices
                .post()
                .uri("/devices/data-source-matches")
                .header("Authorization", authorization)
                .body(target.ownerLookup())
                .retrieve()
                .body(JsonNode.class);
            requireDeviceMatches(page);
            var found = new LinkedHashMap<UUID, AssistantProtocol.ExistingDevice>();
            for (var device : page) {
                var option = existingDevice(device, "deviceId", "deviceName");
                found.putIfAbsent(option.deviceId(), option);
                if (found.size() == MAX_EXISTING_DEVICE_OPTIONS) {
                    break;
                }
            }
            lookup.success(Map.of("matchCount", found.size()));
            return List.copyOf(found.values());
        } catch (RestClientException | IllegalArgumentException failure) {
            throw unavailableDeviceLookup();
        }
    }

    private static AssistantProtocol.ExistingDevice existingDevice(
        JsonNode value,
        String id,
        String name
    ) {
        String label = value.path(name).asText().strip();
        if (label.isEmpty() || label.length() > MAX_RESOURCE_LABEL_CHARACTERS) {
            throw unavailableDeviceLookup();
        }
        return new AssistantProtocol.ExistingDevice(
            UUID.fromString(value.path(id).asText()),
            label
        );
    }

    private static void requireDeviceMatches(JsonNode page) {
        if (page == null || !page.isArray()) {
            throw unavailableDeviceLookup();
        }
    }

    private static StepPreparationFailure unavailableDeviceLookup() {
        return new StepPreparationFailure(
            new AssistantProtocol.Diagnostic(
                "DEPENDENCY",
                DEVICE_IDENTITY_LOOKUP_UNAVAILABLE,
                AssistantMessages.DEVICE_IDENTITY_LOOKUP_UNAVAILABLE.text(),
                List.of(),
                false
            )
        );
    }

    public void revalidateCreatedDevices(ExecutePlanResponse execution, String authorization) {
        if (execution == null) {
            return;
        }
        for (var action : execution.actions()) {
            Object id = action.result().get("deviceId");
            if (id != null) {
                try {
                    UUID.fromString(id.toString());
                } catch (IllegalArgumentException invalid) {
                    throw AiAgentFailure.RECORDED_RESOURCE_INVALID.because(
                        "Recorded resource identity is invalid"
                    );
                }
                read(devices, "/devices/" + id, authorization);
            }
            Object dashboardId = action.result().get("dashboardId");
            if (dashboardId != null) {
                try {
                    UUID.fromString(dashboardId.toString());
                } catch (IllegalArgumentException invalid) {
                    throw AiAgentFailure.RECORDED_RESOURCE_INVALID.because(
                        "Recorded resource identity is invalid"
                    );
                }
                read(dashboards, "/dashboards/" + dashboardId, authorization);
            }
        }
    }

    private List<Map<String, Object>> catalogue(
        JsonNode values,
        PlanningResourceKind kind,
        String idField,
        List<ResourceRef> refs
    ) {
        if (values == null || !values.isArray()) {
            throw AiAgentFailure.CATALOGUE_UNAVAILABLE.because("Catalogue unavailable");
        }
        if (values.size() > MAX_CATALOGUE_CHOICES) {
            throw AiAgentFailure.CATALOGUE_TOO_LARGE.because(
                "Narrow the catalogue to at most " + MAX_CATALOGUE_CHOICES + " choices"
            );
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (JsonNode value : values) {
            String id = value.path(idField).asText();
            if (id.isBlank()) {
                continue;
            }
            ResourceRef ref = new ResourceRef(
                UUID.randomUUID().toString(),
                kind,
                id,
                summary(value)
            );
            refs.add(ref);
            Map<String, Object> entry = StableOrder.copy(ref.summary());
            entry.put("ref", ref.ref());
            if (kind == PlanningResourceKind.TYPE) {
                entry.put("code", id);
            }
            result.add(entry);
        }
        return result;
    }

    private Map<String, Object> summary(JsonNode value) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : List.of("name", "displayName", "type", "code")) {
            if (value.hasNonNull(key) && value.path(key).isTextual()) {
                String text = value.path(key).asText();
                if (text.length() > MAX_RESOURCE_LABEL_CHARACTERS) {
                    throw AiAgentFailure.RESOURCE_LABEL_TOO_LONG.because(
                        "Resource label exceeds limit"
                    );
                }
                result.put(key, text);
            }
        }
        return Map.copyOf(result);
    }

    private JsonNode read(RestClient client, String path, String authorization) {
        return PlanningContextRead.read(client, path, authorization, true);
    }
}
