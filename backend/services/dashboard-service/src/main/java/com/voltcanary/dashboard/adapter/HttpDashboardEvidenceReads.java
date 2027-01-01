package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.security.ResourceAuthorizationPolicy;
import com.voltcanary.dashboard.config.DashboardReadProperties;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.query.DashboardRuleMeasure;
import com.voltcanary.dashboard.query.NativeDashboardRows;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class HttpDashboardEvidenceReads implements DashboardEvidenceReads {

    private static final String SCOPE_PATH = "/internal/dashboard/scope";
    private static final String TARIFFS_PATH = "/internal/dashboard/tariffs";
    private static final String OPERATIONS_PATH = "/internal/dashboard/operations";
    private static final int MAX_ENERGY_INTERVALS = 64;

    private final DashboardReadProperties properties;
    private final ObjectMapper mapper;
    private final OwnerReadClient owners;
    private final DashboardBusinessReads business;

    public HttpDashboardEvidenceReads(
        DashboardReadProperties properties,
        ObjectMapper mapper,
        DashboardBusinessReads business
    ) {
        this.properties = properties;
        this.mapper = mapper;
        this.business = business;
        this.owners = new OwnerReadClient(properties, mapper);
    }

    @Override
    public DashboardActor activeActor(String authorization, UUID userId) {
        JsonNode response = owners.read(
            properties.deviceBaseUrl(),
            SCOPE_PATH,
            OwnerRefusal.EVIDENCE,
            authorization,
            mapper.createObjectNode().put("mode", DashboardScopeMode.UNBOUND.name())
        );
        if (
            !userId.toString().equals(response.path("userId").asText()) ||
            !response.path("devices").isArray() ||
            !response.path("devices").isEmpty() ||
            response.path("evaluatedCount").asLong(-1) != 0
        ) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Invalid active actor scope response"
            );
        }
        try {
            return new DashboardActor(userId, UUID.fromString(response.path("accountId").asText()));
        } catch (IllegalArgumentException invalid) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Invalid active account identifier"
            );
        }
    }

    @Override
    public ScopeSnapshot scope(String authorization, DashboardActor actor, Scope scope) {
        return scopeForAction(authorization, actor, scope, ResourceAction.DEVICE_READ);
    }

    @Override
    public ScopeSnapshot scopeForAction(
        String authorization,
        DashboardActor actor,
        Scope scope,
        ResourceAction action
    ) {
        var body = (ObjectNode) mapper.valueToTree(scope);
        if (scope.workspaceId() != null) {
            body.put("action", action.wireValue());
        }
        JsonNode response = owners.read(
            properties.deviceBaseUrl(),
            SCOPE_PATH,
            OwnerRefusal.EVIDENCE,
            authorization,
            body
        );
        ScopeSnapshot snapshot;
        try {
            snapshot = mapper.convertValue(response, ScopeSnapshot.class);
        } catch (IllegalArgumentException exception) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Invalid device scope response"
            );
        }
        if (
            !actor.userId().equals(snapshot.userId()) ||
            !(scope.workspaceId() == null ? actor.accountId() : scope.accountId()).equals(
                snapshot.accountId()
            ) ||
            snapshot.devices() == null ||
            snapshot.devices().size() > ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION ||
            snapshot.devices().size() != snapshot.evaluatedCount() ||
            snapshot.requestedCount() < snapshot.evaluatedCount()
        ) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Device scope ownership/count mismatch"
            );
        }
        return snapshot;
    }

    @Override
    public JsonNode positions(String authorization, DashboardActor actor, ReadRequest request) {
        if (request.deviceIds().isEmpty()) {
            var empty = mapper.createObjectNode().put("evaluatedCount", 0);
            empty.putArray("authorizedDeviceIds");
            empty.putObject("positions").putObject("latest").putNull("position");
            return empty;
        }
        var body = mapper
            .createObjectNode()
            .put("deviceId", request.deviceIds().getFirst().toString())
            .put("sourceId", request.sourceId());
        if (request.vehicleSources() != null) {
            body.remove(List.of("deviceId", "sourceId"));
            var allowedSources = new TreeMap<UUID, String>();
            request
                .deviceIds()
                .forEach(id -> allowedSources.put(id, request.vehicleSources().get(id)));
            body.set("vehicleSources", mapper.valueToTree(allowedSources));
        }
        body.set("scope", requestBody(actor, request));
        var evidence = owners.read(
            properties.telemetryBaseUrl(),
            "/internal/dashboard/positions",
            OwnerRefusal.EVIDENCE,
            authorization,
            body
        );
        var result = mapper.createObjectNode().put("evaluatedCount", request.deviceIds().size());
        result.set("authorizedDeviceIds", mapper.valueToTree(request.deviceIds()));
        return result.set("positions", evidence);
    }

    @Override
    public JsonNode telemetry(String authorization, DashboardActor actor, ReadRequest request) {
        return owners.read(
            properties.telemetryBaseUrl(),
            "/internal/dashboard/telemetry",
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
    }

    @Override
    public JsonNode energy(String authorization, DashboardActor actor, ReadRequest request) {
        return owners.read(
            properties.telemetryBaseUrl(),
            "/internal/dashboard/energy",
            OwnerRefusal.METERS,
            authorization,
            energyBody(actor, request)
        );
    }

    @Override
    public JsonNode energyValidation(
        String authorization,
        DashboardActor actor,
        ReadRequest request
    ) {
        return owners.read(
            properties.telemetryBaseUrl(),
            "/internal/dashboard/energy-validation",
            OwnerRefusal.METERS,
            authorization,
            energyBody(actor, request)
        );
    }

    private JsonNode energyBody(DashboardActor actor, ReadRequest request) {
        var body = mapper
            .createObjectNode()
            .put("independentMetersConfirmed", request.independentMetersConfirmed());
        var scope = (ObjectNode) requestBody(actor, request);
        scope.remove("independentMetersConfirmed");
        return body.set("scope", scope);
    }

    @Override
    public JsonNode analytics(String authorization, DashboardActor actor, ReadRequest request) {
        return owners.read(
            properties.analyticsBaseUrl(),
            "/internal/dashboard/analytics",
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
    }

    @Override
    public JsonNode incidents(String authorization, DashboardActor actor, ReadRequest request) {
        return owners.read(
            properties.alertBaseUrl(),
            "/internal/dashboard/incidents",
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
    }

    @Override
    public JsonNode maintenance(String authorization, DashboardActor actor, ReadRequest request) {
        return owners.read(
            properties.deviceBaseUrl(),
            "/internal/dashboard/maintenance",
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
    }

    private JsonNode requestBody(DashboardActor actor, ReadRequest request) {
        var body = mapper.valueToTree(request);
        ((ObjectNode) body).remove(List.of("sourceId", "vehicleSources"));
        ((ObjectNode) body).put("userId", actor.userId().toString());
        return body;
    }

    @Override
    public JsonNode cost(String authorization, DashboardActor actor, ReadRequest request) {
        JsonNode tariffs = owners.read(
            properties.deviceBaseUrl(),
            TARIFFS_PATH,
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
        qualifiedBusinessSource(request, tariffs);
        return business.batched(
            energy -> business.cost(request, tariffs, energy),
            intervals -> energyBatch(authorization, actor, request, intervals)
        );
    }

    @Override
    public JsonNode businessVersion(
        String authorization,
        DashboardActor actor,
        ReadRequest request,
        EvidenceOwner owner
    ) {
        boolean cost = owner == EvidenceOwner.COST;
        String path = cost ? TARIFFS_PATH : OPERATIONS_PATH;
        String field = cost ? "tariffs" : "operations";
        var source = owners.read(
            properties.deviceBaseUrl(),
            path,
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
        qualifiedBusinessSource(request, source);
        var fingerprint = mapper.createObjectNode().set("current", source.path(field));
        if (owner == EvidenceOwner.OPERATIONS && request.time().compareFrom() != null) {
            var previous = business.interval(
                request,
                request.time().compareFrom(),
                request.time().compareTo()
            );
            var baseline = owners.read(
                properties.deviceBaseUrl(),
                path,
                OwnerRefusal.EVIDENCE,
                authorization,
                requestBody(actor, previous)
            );
            qualifiedBusinessSource(previous, baseline);
            ((ObjectNode) fingerprint).set("baseline", baseline.path(field));
        }
        return fingerprint;
    }

    @Override
    public JsonNode operations(String authorization, DashboardActor actor, ReadRequest request) {
        JsonNode facts = owners.read(
            properties.deviceBaseUrl(),
            OPERATIONS_PATH,
            OwnerRefusal.EVIDENCE,
            authorization,
            requestBody(actor, request)
        );
        qualifiedBusinessSource(request, facts);
        var result = business.batched(
            energy -> business.operations(request, facts, energy),
            intervals -> energyBatch(authorization, actor, request, intervals)
        );
        if (request.time().compareFrom() != null && request.time().compareTo() != null) {
            var previousRequest = business.interval(
                request,
                request.time().compareFrom(),
                request.time().compareTo()
            );
            var previousFacts = owners.read(
                properties.deviceBaseUrl(),
                OPERATIONS_PATH,
                OwnerRefusal.EVIDENCE,
                authorization,
                requestBody(actor, previousRequest)
            );
            qualifiedBusinessSource(previousRequest, previousFacts);
            var baseline = business.batched(
                energy -> business.operations(previousRequest, previousFacts, energy),
                intervals -> energyBatch(authorization, actor, previousRequest, intervals)
            );
            business.compareOperations(result, baseline);
        }
        return result;
    }

    @Override
    public JsonNode nativeRows(String authorization, JsonNode document) {
        var dataset = NativeDashboardRows.validate(document);
        return owners.read(
            properties.deviceBaseUrl(),
            "/data/datasets/" + dataset + "/query",
            OwnerRefusal.TABLE,
            authorization,
            mapper.createObjectNode().set("document", document)
        );
    }

    @Override
    public JsonNode ruleMeasure(String authorization, DashboardActor actor, JsonNode selection) {
        var query = DashboardRuleMeasure.parse(selection);
        var body = mapper
            .createObjectNode()
            .put("account", actor.accountId().toString())
            .put("epoch", query.epoch().toString())
            .put("measure", query.measure().toString());
        return owners.read(
            properties.analyticsBaseUrl(),
            "/analytics/configurable/rule-cutovers/historical-measure",
            OwnerRefusal.RULE_MEASURE,
            authorization,
            body,
            actor.userId()
        );
    }

    private List<JsonNode> energyBatch(
        String authorization,
        DashboardActor actor,
        ReadRequest scope,
        List<ReadRequest> intervals
    ) {
        if (intervals.size() > MAX_ENERGY_INTERVALS) {
            throw failed(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "At most " + MAX_ENERGY_INTERVALS + " energy intervals are supported"
            );
        }
        var body = mapper.createObjectNode().set("scope", requestBody(actor, scope));
        var requests = ((ObjectNode) body).putArray("intervals");
        for (int i = 0; i < intervals.size(); i++) {
            var interval = intervals.get(i);
            var item = requests
                .addObject()
                .put("key", Integer.toString(i))
                .put("from", interval.time().from().toString())
                .put("to", interval.time().to().toString())
                .put("independentMetersConfirmed", interval.independentMetersConfirmed());
            item.set("deviceIds", mapper.valueToTree(interval.deviceIds()));
        }
        var response = owners.read(
            properties.telemetryBaseUrl(),
            "/internal/dashboard/energy-batch",
            OwnerRefusal.METERS,
            authorization,
            body
        );
        if (
            !scope.time().asOf().toString().equals(response.path("asOf").asText()) ||
            response.path("intervals").size() != intervals.size()
        ) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Energy batch watermark or interval count differs"
            );
        }
        var results = new ArrayList<JsonNode>();
        for (int i = 0; i < intervals.size(); i++) {
            results.add(response.path("intervals").path(Integer.toString(i)));
        }
        return results;
    }

    private void qualifiedBusinessSource(ReadRequest request, JsonNode source) {
        if (source.path("deniedBindingCount").asLong() > 0) {
            throw failed(DashboardFailureCode.NO_ACCESS, "Business input scope changed");
        }
        var ids = new HashSet<String>();
        source.path("authorizedDeviceIds").forEach(id -> ids.add(id.asText()));
        var expected = request
            .deviceIds()
            .stream()
            .map(Object::toString)
            .collect(Collectors.toSet());
        if (
            !source.path("authorizedDeviceIds").isArray() ||
            source.path("authorizedDeviceIds").size() != ids.size() ||
            !ids.equals(expected) ||
            source.path("evaluatedCount").asInt(-1) != expected.size()
        ) {
            throw failed(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Business input scope differs"
            );
        }
    }

    private DashboardFailure failed(DashboardFailureCode code, String message) {
        return new DashboardFailure(code, message);
    }
}
