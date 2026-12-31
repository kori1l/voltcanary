package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.dashboard.contract.QueryTypes.Comparison;
import com.voltcanary.dashboard.domain.DashboardCoverage;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Combines the business inputs of the device service with the energy of the telemetry service. */
@Component
public class DashboardBusinessReads {

    private final ObjectMapper mapper;
    private final Clock clock;
    private final EnergyCostEstimate costs;
    private final OperationCycleEvidence cycles;

    public DashboardBusinessReads(ObjectMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
        this.costs = new EnergyCostEstimate(mapper);
        this.cycles = new OperationCycleEvidence(mapper);
    }

    public ObjectNode batched(
        Function<Function<ReadRequest, JsonNode>, ObjectNode> calculation,
        Function<List<ReadRequest>, List<JsonNode>> batch
    ) {
        var intervals = new LinkedHashSet<ReadRequest>();
        calculation.apply(request -> {
            intervals.add(request);
            return mapper.createObjectNode().set("period", mapper.createObjectNode());
        });
        var requests = List.copyOf(intervals);
        if (requests.isEmpty()) {
            return calculation.apply(request -> {
                throw new IllegalStateException("Unexpected interval");
            });
        }
        var results = batch.apply(requests);
        if (results.size() != requests.size()) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Energy batch interval count differs"
            );
        }
        var memo = new HashMap<ReadRequest, JsonNode>();
        for (int i = 0; i < requests.size(); i++) {
            JsonNode result = results.get(i);
            if (result.path("deniedBindingCount").asLong() > 0) {
                throw new DashboardFailure(
                    DashboardFailureCode.NO_ACCESS,
                    "Energy interval scope changed"
                );
            }
            var ids = new HashSet<String>();
            result.path("authorizedDeviceIds").forEach(id -> ids.add(id.asText()));
            var expected = requests
                .get(i)
                .deviceIds()
                .stream()
                .map(Object::toString)
                .collect(Collectors.toSet());
            if (
                !ids.equals(expected) || result.path("evaluatedCount").asInt(-1) != expected.size()
            ) {
                throw new DashboardFailure(
                    DashboardFailureCode.INVALID_READ_RESPONSE,
                    "Energy interval scope differs"
                );
            }
            memo.put(requests.get(i), result);
        }
        return calculation.apply(memo::get);
    }

    public ReadRequest interval(ReadRequest request, Instant from, Instant to) {
        return EnergyIntervals.of(request, from, to);
    }

    public ObjectNode cost(
        ReadRequest request,
        JsonNode tariffSource,
        Function<ReadRequest, JsonNode> energy
    ) {
        ObjectNode result = costPeriod(request, tariffSource, energy);
        if (request.time().compareFrom() != null && request.time().compareTo() != null) {
            var baselineRequest = interval(
                request,
                request.time().compareFrom(),
                request.time().compareTo()
            );
            var baseline = costPeriod(baselineRequest, tariffSource, energy);
            result.set("baseline", baseline.path("estimate"));
            var current = result.path("estimate");
            var previous = baseline.path("estimate");
            boolean comparable =
                Duration.between(request.time().from(), request.time().to()).equals(
                    Duration.between(baselineRequest.time().from(), baselineRequest.time().to())
                ) &&
                DashboardCoverage.COMPLETE.matches(current.path("coverage")) &&
                DashboardCoverage.COMPLETE.matches(previous.path("coverage")) &&
                current.path("currency").equals(previous.path("currency"));
            result.set(
                "comparison",
                mapper.valueToTree(
                    Comparison.of(
                        comparable ? current.path("amount").asDouble() : null,
                        comparable ? previous.path("amount").asDouble() : null
                    )
                )
            );
        }
        return result;
    }

    private ObjectNode costPeriod(
        ReadRequest request,
        JsonNode tariffSource,
        Function<ReadRequest, JsonNode> energy
    ) {
        var result = envelope(request);
        result.set("estimate", costs.estimate(request, tariffSource, energy));
        return result;
    }

    public ObjectNode operations(
        ReadRequest request,
        JsonNode source,
        Function<ReadRequest, JsonNode> energy
    ) {
        var result = envelope(request);
        result.set("operations", cycles.operations(request, source, energy));
        return result.put("factPolicy", OperationCycleEvidence.FACT_POLICY);
    }

    /** Adds the previous period and the comparison of every device that both periods contain. */
    public void compareOperations(ObjectNode result, JsonNode baseline) {
        result.set("baseline", baseline.path("operations"));
        cycles.compare(result.path("operations"), baseline.path("operations"));
    }

    private ObjectNode envelope(ReadRequest request) {
        var node = mapper
            .createObjectNode()
            .put("evaluatedCount", request.deviceIds().size())
            .put("deniedBindingCount", 0)
            .put("queryAt", clock.instant().toString());
        node.set("authorizedDeviceIds", mapper.valueToTree(request.deviceIds()));
        return node;
    }
}
