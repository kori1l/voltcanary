package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.aiagent.domain.DashboardOperationValues;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.SkillRegistry;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts.Session;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.events.CanonicalUuid;
import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/** Ordinary authorized domain reads. Capability matrices remain owned by dashboard-service. */
public final class ScopedDomainContextLoaders {

    public record Definition(
        String id,
        String argumentsSchemaId,
        JsonNode argumentsSchema,
        ContextSources.Loader loader
    ) {}

    private final ObjectMapper mapper;
    private final ProtocolValidator validator;
    private final AuthorizedPlanningContext authority;
    private final RestClient devices;
    private final RestClient dashboards;
    private final Clock clock;

    public ScopedDomainContextLoaders(
        ObjectMapper mapper,
        ProtocolValidator validator,
        AuthorizedPlanningContext authority,
        AiAgentProperties properties,
        RestClient.Builder builder,
        Clock clock
    ) {
        this.mapper = mapper;
        this.validator = validator;
        this.authority = authority;
        this.devices = builder.clone().baseUrl(properties.getServices().getDeviceBaseUrl()).build();
        this.dashboards = builder
            .clone()
            .baseUrl(properties.getServices().getDashboardBaseUrl())
            .build();
        this.clock = clock;
    }

    public List<Definition> definitions() {
        return List.of(
            definition(
                ScopedDomainLoaderId.DEVICE_CATALOGUE,
                Map.of("search", string(ScopedDomainLoaderLimits.MAX_SEARCH_CHARACTERS)),
                List.of()
            ),
            definition(ScopedDomainLoaderId.DEVICE_TYPES, Map.of(), List.of()),
            definition(
                ScopedDomainLoaderId.LOCATION_CATALOGUE,
                Map.of("search", string(ScopedDomainLoaderLimits.MAX_SEARCH_CHARACTERS)),
                List.of()
            ),
            definition(
                ScopedDomainLoaderId.DEVICE_READ,
                Map.of("deviceId", uuid()),
                List.of("deviceId")
            ),
            definition(
                ScopedDomainLoaderId.SOURCE_LIST,
                Map.of("deviceId", uuid()),
                List.of("deviceId")
            ),
            definition(
                ScopedDomainLoaderId.DASHBOARD_READ,
                Map.of("dashboardId", uuid()),
                List.of("dashboardId")
            ),
            definition(ScopedDomainLoaderId.DASHBOARD_WIDGET_TYPES, Map.of(), List.of()),
            definition(
                ScopedDomainLoaderId.DASHBOARD_CAPABILITIES,
                Map.of(
                    "deviceIds",
                    ((ObjectNode) array(uuid(), ScopedDomainLoaderLimits.MAX_CAPABILITY_DEVICES))
                        .put("minItems", ScopedDomainLoaderLimits.MIN_CAPABILITY_DEVICES)
                        .put("uniqueItems", true),
                    "period",
                    enumeration(
                        Arrays.stream(DashboardOperationValues.Period.values())
                            .map(DashboardOperationValues.Period::wireValue)
                            .toArray(String[]::new)
                    ),
                    "purpose",
                    enumeration(
                        Arrays.stream(ScopedDashboardPurpose.values())
                            .map(ScopedDashboardPurpose::wireValue)
                            .toArray(String[]::new)
                    )
                ),
                List.of("deviceIds")
            )
        );
    }

    private Definition definition(
        ScopedDomainLoaderId id,
        Map<String, JsonNode> fields,
        List<String> required
    ) {
        JsonNode argumentsSchema = object(fields, required);
        var resultSchema = resultSchema(id);
        var loader = new ContextSources.Loader() {
            public String id() {
                return id.wireValue();
            }

            public JsonNode resultSchema() {
                return resultSchema.deepCopy();
            }

            public ContextSources.Page load(
                IntentPlans.ModelInput input,
                Session session,
                JsonNode arguments,
                ContextSources.Position position
            ) {
                if (position != null) {
                    throw IntentPlans.reject("CONTEXT_CURSOR_UNSUPPORTED");
                }
                if (
                    !session
                        .owner()
                        .equals(authority.scope(session.user(), session.authorization()))
                ) {
                    throw new IntentPlans.Rejected(FailureKind.FORBIDDEN, "CONTEXT_SCOPE_CHANGED");
                }
                validator.validateRegistered(argumentsSchema, arguments);
                var data = fetch(id, arguments, session);
                validator.validateRegistered(resultSchema, data);
                return new ContextSources.Page(
                    SkillRegistry.digest(data.toString()),
                    clock.instant(),
                    data,
                    null
                );
            }
        };
        return new Definition(id.wireValue(), id.wireValue() + ":args:v1", argumentsSchema, loader);
    }

    private JsonNode fetch(ScopedDomainLoaderId id, JsonNode args, Session session) {
        JsonNode response = request(id, args, session);
        var result = mapper.createObjectNode();
        var items = result.putArray("items");
        var diagnostics = result.putArray("diagnostics");
        JsonNode values;
        if (id == ScopedDomainLoaderId.DASHBOARD_CAPABILITIES) {
            if (
                !response.path("snapshotId").isTextual() || !response.path("diagnostics").isArray()
            ) {
                throw unavailable();
            }
            values = response.path("choices");
            for (var diagnostic : response.path("diagnostics")) {
                diagnostics.add(
                    select(diagnostic, List.of("code", "message", "deviceId", "key", "choiceIds"))
                );
            }
        } else if (id.readsSingleResource()) {
            values = mapper.createArrayNode().add(response);
        } else {
            values = response;
        }
        if (!values.isArray()) {
            throw unavailable();
        }
        if (values.size() > ScopedDomainLoaderLimits.MAX_CHOICES) {
            throw IntentPlans.reject("CONTEXT_CANDIDATES_REQUIRE_NARROWING");
        }
        for (var value : values) {
            addChoice(items, id, value);
        }
        return result;
    }

    private JsonNode request(ScopedDomainLoaderId id, JsonNode args, Session session) {
        return switch (id) {
            case DASHBOARD_CAPABILITIES -> read(
                dashboards,
                "/dashboards/composition/capabilities",
                args,
                session
            );
            case DASHBOARD_WIDGET_TYPES -> read(
                dashboards,
                "/dashboards/composition/widget-types",
                null,
                session
            );
            case DASHBOARD_READ -> read(
                dashboards,
                "/dashboards/" + UUID.fromString(args.path("dashboardId").asText()),
                null,
                session
            );
            case SOURCE_LIST -> read(
                devices,
                "/devices/" + UUID.fromString(args.path("deviceId").asText()) + "/data-sources",
                null,
                session
            );
            case DEVICE_READ -> read(
                devices,
                "/devices/" + UUID.fromString(args.path("deviceId").asText()),
                null,
                session
            );
            case DEVICE_TYPES -> read(devices, "/device-types", null, session);
            case DEVICE_CATALOGUE, LOCATION_CATALOGUE -> {
                String path =
                    id == ScopedDomainLoaderId.DEVICE_CATALOGUE ? "/devices" : "/locations";
                String query = UriComponentsBuilder.fromPath(path)
                    .queryParam(
                        "limit",
                        ScopedDomainLoaderLimits.MAX_CHOICES +
                            ScopedDomainLoaderLimits.CATALOGUE_OVERFLOW_LOOKAHEAD
                    )
                    .queryParamIfPresent(
                        "search",
                        Optional.ofNullable(
                            args.has("search") ? args.path("search").asText() : null
                        )
                    )
                    .build()
                    .encode()
                    .toUriString();
                yield read(devices, query, null, session);
            }
        };
    }

    private void addChoice(ArrayNode items, ScopedDomainLoaderId id, JsonNode value) {
        var properties = select(value, fields(id));
        String identity =
            id == ScopedDomainLoaderId.DASHBOARD_READ
                ? value.at("/dashboard/id").asText()
                : value.path(identityField(id)).asText();
        if (identity.isBlank()) {
            throw unavailable();
        }
        String label = value
            .path("name")
            .asText(value.path("label").asText(value.path("title").asText(identity)));
        if (label.isBlank()) {
            label = identity;
        }
        // Reference is an identity hint, never access authority. Every use must reauthorize.
        var choice = items
            .addObject()
            .put("ref", SkillRegistry.digest(id.wireValue() + ":" + identity))
            .put("kind", id.wireValue())
            .put("label", label);
        choice.set("properties", properties);
    }

    private JsonNode read(RestClient client, String path, JsonNode body, Session session) {
        try {
            JsonNode response =
                body == null
                    ? client
                          .get()
                          .uri(path)
                          .header("Authorization", session.authorization())
                          .retrieve()
                          .body(JsonNode.class)
                    : client
                          .post()
                          .uri(path)
                          .header("Authorization", session.authorization())
                          .body(body)
                          .retrieve()
                          .body(JsonNode.class);
            if (response == null) {
                throw unavailable();
            }
            validator.parse(response.toString());
            return response;
        } catch (RestClientResponseException failure) {
            var status = failure.getStatusCode();
            if (
                status.isSameCodeAs(HttpStatus.NOT_FOUND) ||
                status.isSameCodeAs(HttpStatus.FORBIDDEN)
            ) {
                throw new IntentPlans.Rejected(
                    FailureKind.NOT_FOUND,
                    "CONTEXT_RESOURCE_UNAVAILABLE"
                );
            }
            if (status.isSameCodeAs(HttpStatus.UNPROCESSABLE_CONTENT)) {
                throw IntentPlans.reject("CONTEXT_CANDIDATES_REQUIRE_NARROWING");
            }
            throw unavailable();
        } catch (RestClientException failure) {
            throw unavailable();
        }
    }

    private List<String> fields(ScopedDomainLoaderId id) {
        return switch (id) {
            case SOURCE_LIST -> List.of(
                "id",
                "deviceId",
                "sourceType",
                "protocol",
                "externalId",
                "homeRegion"
            );
            case DEVICE_TYPES -> List.of("code", "name", "displayName", "description");
            case LOCATION_CATALOGUE -> List.of("id", "name", "description", "parentId");
            case DASHBOARD_READ -> List.of(
                "dashboard",
                "definition",
                "revision",
                "draftEtag",
                "permissions",
                "unsupportedWidgetIds"
            );
            case DASHBOARD_WIDGET_TYPES -> List.of(
                "type",
                "typeVersion",
                "title",
                "reducers",
                "visualizations",
                "capabilities"
            );
            case DASHBOARD_CAPABILITIES -> List.of(
                "choiceId",
                "deviceId",
                "sourceId",
                "externalSourceId",
                "family",
                "key",
                "label",
                "valueType",
                "unit",
                "currentStatus",
                "sourceFreshness",
                "historyStatus",
                "recordedAt",
                "views"
            );
            case DEVICE_CATALOGUE, DEVICE_READ -> List.of(
                "id",
                "name",
                "type",
                "manufacturer",
                "model",
                "locationId",
                "status"
            );
        };
    }

    private String identityField(ScopedDomainLoaderId id) {
        return switch (id) {
            case DEVICE_TYPES -> "code";
            case DASHBOARD_WIDGET_TYPES -> "type";
            case DASHBOARD_CAPABILITIES -> "choiceId";
            case
                DEVICE_CATALOGUE,
                LOCATION_CATALOGUE,
                DEVICE_READ,
                SOURCE_LIST,
                DASHBOARD_READ -> "id";
        };
    }

    private ObjectNode select(JsonNode value, List<String> fields) {
        if (!value.isObject()) {
            throw unavailable();
        }
        var result = mapper.createObjectNode();
        fields.forEach(field -> {
            if (value.has(field)) {
                result.set(field, value.get(field));
            }
        });
        return result;
    }

    private JsonNode resultSchema(ScopedDomainLoaderId id) {
        var properties = new LinkedHashMap<String, JsonNode>();
        for (String field : fields(id)) {
            properties.put(field, mapper.createObjectNode());
        }
        var choice = object(
            Map.of(
                "ref",
                string(ScopedDomainLoaderLimits.MAX_REFERENCE_CHARACTERS),
                "kind",
                string(ScopedDomainLoaderLimits.MAX_KIND_CHARACTERS),
                "label",
                string(ScopedDomainLoaderLimits.MAX_LABEL_CHARACTERS),
                "properties",
                object(properties, List.of())
            ),
            List.of("ref", "kind", "label", "properties")
        );
        var diagnostic = object(
            Map.of(
                "code",
                string(ScopedDomainLoaderLimits.MAX_DIAGNOSTIC_CODE_CHARACTERS),
                "message",
                string(ScopedDomainLoaderLimits.MAX_DIAGNOSTIC_MESSAGE_CHARACTERS),
                "deviceId",
                mapper.createObjectNode(),
                "key",
                mapper.createObjectNode(),
                "choiceIds",
                array(
                    string(ScopedDomainLoaderLimits.MAX_REFERENCE_CHARACTERS),
                    ScopedDomainLoaderLimits.MAX_DIAGNOSTIC_CHOICE_IDS
                )
            ),
            List.of("code", "message")
        );
        return object(
            Map.of(
                "items",
                array(choice, ScopedDomainLoaderLimits.MAX_CHOICES),
                "diagnostics",
                array(diagnostic, ScopedDomainLoaderLimits.MAX_DIAGNOSTICS)
            ),
            List.of("items", "diagnostics")
        );
    }

    private JsonNode object(Map<String, JsonNode> fields, List<String> required) {
        var result = mapper
            .createObjectNode()
            .put("type", "object")
            .put("additionalProperties", false);
        var properties = result.putObject("properties");
        fields.forEach(properties::set);
        var needs = result.putArray("required");
        required.forEach(needs::add);
        return result;
    }

    private JsonNode string(int max) {
        return mapper
            .createObjectNode()
            .put("type", "string")
            .put("minLength", ScopedDomainLoaderLimits.MIN_TEXT_CHARACTERS)
            .put("maxLength", max);
    }

    private JsonNode uuid() {
        return ((ObjectNode) string(CanonicalUuid.TEXT_LENGTH)).put("format", "uuid");
    }

    private JsonNode array(JsonNode items, int max) {
        var result = mapper.createObjectNode().put("type", "array").put("maxItems", max);
        result.set("items", items);
        return result;
    }

    private JsonNode enumeration(String... values) {
        var result = mapper.createObjectNode().put("type", "string");
        var allowed = result.putArray("enum");
        for (String value : values) {
            allowed.add(value);
        }
        return result;
    }

    private static IntentPlans.Rejected unavailable() {
        return new IntentPlans.Rejected(FailureKind.UNAVAILABLE, "CONTEXT_DEPENDENCY_UNAVAILABLE");
    }
}
