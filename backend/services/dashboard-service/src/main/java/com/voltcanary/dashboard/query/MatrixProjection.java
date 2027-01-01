package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.domain.EvidenceOwner;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** One row for each location; every column states the moment that it describes. */
@RequiredArgsConstructor
final class MatrixProjection {

    private static final String UNASSIGNED_NAME = "Unassigned";

    private final ObjectMapper mapper;

    void write(
        ObjectNode result,
        Config config,
        Frame frame,
        ScopeSnapshot scope,
        Map<EvidenceOwner, JsonNode> evidence
    ) {
        ArrayNode rows = result.putArray("rows");
        for (var location : scope.locations()) {
            var ids = scope
                .devices()
                .stream()
                .filter(device -> location.id().equals(device.locationId()))
                .map(device -> device.id().toString())
                .collect(Collectors.toSet());
            ObjectNode row = rows
                .addObject()
                .put("locationId", location.id().toString())
                .put("name", location.name())
                .put("registered", ids.size());
            matrixRow(row, ids, config, frame, scope, evidence);
        }
        var unassigned = scope
            .devices()
            .stream()
            .filter(device -> device.locationId() == null)
            .map(device -> device.id().toString())
            .collect(Collectors.toSet());
        if (!unassigned.isEmpty()) {
            ObjectNode row = rows
                .addObject()
                .putNull("locationId")
                .put("name", UNASSIGNED_NAME)
                .put("registered", unassigned.size());
            matrixRow(row, unassigned, config, frame, scope, evidence);
        }
        result
            .putObject("columnTimeBasis")
            .put("registered", MatrixTimeBasis.SNAPSHOT.name())
            .put("freshness", MatrixTimeBasis.MEASUREMENT_AGE_AT_ASOF.name())
            .put("risk", MatrixTimeBasis.LATEST_STORED_RECORD_AT_ASOF.name())
            .put("activeIncidents", MatrixTimeBasis.CURRENT_STATUS_AT_OWNER_READ.name())
            .put("energy", MatrixTimeBasis.UNSUPPORTED_DEPENDENCY.name());
        result.put("total", rows.size());
        ArrayNode visible = mapper.createArrayNode();
        for (
            int i = config.offset();
            i < Math.min(rows.size(), config.offset() + config.rows());
            i++
        ) {
            visible.add(rows.get(i));
        }
        result.set("rows", visible);
        result.put("hasNext", config.offset() + visible.size() < rows.size());
    }

    private void matrixRow(
        ObjectNode row,
        Set<String> ids,
        Config config,
        Frame frame,
        ScopeSnapshot scope,
        Map<EvidenceOwner, JsonNode> evidence
    ) {
        long active = 0,
            critical = 0,
            riskKnown = 0;
        double riskSum = 0;
        for (JsonNode incident : evidence.get(EvidenceOwner.INCIDENTS).path("byDevice")) {
            if (ids.contains(incident.path("deviceId").asText())) {
                active += incident.path("activeNow").asLong();
                critical += incident.path("criticalOpenNow").asLong();
            }
        }
        for (JsonNode risk : evidence.get(EvidenceOwner.ANALYTICS).path("risks")) {
            if (ids.contains(risk.path("deviceId").asText()) && risk.path("score").isNumber()) {
                riskKnown++;
                riskSum += risk.path("score").asDouble();
            }
        }
        row.put("activeIncidents", active)
            .put("criticalIncidents", critical)
            .put("riskEvidenceDevices", riskKnown)
            .put(
                "timeBasis",
                MatrixTimeBasis.CURRENT_REGISTRATION_AND_STORED_RECORDS_AT_ASOF.name()
            );
        row.putNull("energy");
        row.put("energyState", MatrixTimeBasis.UNSUPPORTED_DEPENDENCY.name());
        if (riskKnown == 0 || !Double.isFinite(riskSum)) {
            row.putNull("riskMean");
        } else {
            row.put("riskMean", riskSum / riskKnown);
        }
        Set<String> measured = new HashSet<>();
        for (JsonNode sample : evidence.get(EvidenceOwner.TELEMETRY).path("latest")) {
            if (ids.contains(sample.path("deviceId").asText())) {
                measured.add(sample.path("deviceId").asText());
            }
        }
        row.put("measurementEvidenceDevices", measured.size()).put(
            "measurementUnknownDevices",
            ids.size() - measured.size()
        );
        var subset = scope
            .devices()
            .stream()
            .filter(device -> ids.contains(device.id().toString()))
            .toList();
        ObjectNode age = mapper.createObjectNode();
        FreshnessProjection.write(
            age,
            config,
            frame,
            new ScopeSnapshot(
                scope.userId(),
                scope.accountId(),
                subset.size(),
                subset.size(),
                0,
                subset,
                List.of(),
                false,
                scope.resolvedAt()
            ),
            evidence.get(EvidenceOwner.TELEMETRY)
        );
        row.set("freshness", age.path("counts"));
    }
}
