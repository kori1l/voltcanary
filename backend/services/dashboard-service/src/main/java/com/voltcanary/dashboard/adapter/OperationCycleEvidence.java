package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.OperatingSchedule;
import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.common.business.OperationalFactCompleteness;
import com.voltcanary.common.business.OperationalFactKind;
import com.voltcanary.dashboard.contract.QueryTypes.Comparison;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.domain.DashboardCoverage;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.OperationalWindows;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

/** Uptime and cycles of confirmed facts; measured gaps or spikes never create a cycle. */
@RequiredArgsConstructor
final class OperationCycleEvidence {

    private static final int MAX_CYCLE_ENERGY_READS = 32;
    private static final int ENERGY_PER_CYCLE_SCALE = 8;
    static final String FACT_POLICY = "CONFIRMED_EVENTS_NO_SPIKE_OR_GAP_INFERENCE";

    private final ObjectMapper mapper;
    private final OperationalWindows windows = new OperationalWindows();

    ArrayNode operations(
        ReadRequest request,
        JsonNode source,
        Function<ReadRequest, JsonNode> energy
    ) {
        ArrayNode output = mapper.createArrayNode();
        int energyReads = 0;
        for (JsonNode device : source.path("operations")) {
            List<OperationalFact> facts = list(device.path("facts"), OperationalFact.class);
            List<OperatingSchedule> schedules = list(
                device.path("schedules"),
                OperatingSchedule.class
            );
            var item = output.addObject().put("deviceId", device.path("deviceId").asText());
            item.set(
                "uptime",
                mapper.valueToTree(
                    windows.calculate(facts, schedules, request.time().from(), request.time().to())
                )
            );
            energyReads = cycles(item, facts, request, energy, energyReads);
        }
        return output;
    }

    /** Adds the cycles of one device and returns the number of energy reads used so far. */
    private int cycles(
        ObjectNode item,
        List<OperationalFact> facts,
        ReadRequest request,
        Function<ReadRequest, JsonNode> energy,
        int usedEnergyReads
    ) {
        int energyReads = usedEnergyReads;
        int completed = 0,
            aborted = 0,
            incomplete = 0,
            qualified = 0;
        BigDecimal consumption = BigDecimal.ZERO;
        ArrayNode cycles = item.putArray("cycles");
        for (var fact : facts) {
            if (fact.kind() != OperationalFactKind.CYCLE) {
                continue;
            }
            if (fact.completeness() == OperationalFactCompleteness.ABORTED) {
                aborted++;
                continue;
            }
            if (!completedInside(fact, request.time())) {
                incomplete++;
                continue;
            }
            completed++;
            if (++energyReads > MAX_CYCLE_ENERGY_READS) {
                throw new DashboardFailure(
                    DashboardFailureCode.LIMIT_EXCEEDED,
                    "Choose at most " + MAX_CYCLE_ENERGY_READS + " confirmed cycles per read"
                );
            }
            JsonNode period = energy.apply(EnergyIntervals.ofDevice(request, fact)).path("period");
            cycles
                .addObject()
                .put("eventId", fact.eventId().toString())
                .put("version", fact.version())
                .set("energy", period);
            if (
                DashboardCoverage.COMPLETE.matches(period.path("coverage")) &&
                period.path("energyKWh").isNumber()
            ) {
                qualified++;
                consumption = consumption.add(period.path("energyKWh").decimalValue());
            }
        }
        item.put("completedCycles", completed)
            .put("abortedCycles", aborted)
            .put("incompleteCycles", incomplete)
            .put("qualifiedCycles", qualified);
        if (qualified > 0) {
            item.put(
                "energyPerCycleKWh",
                consumption.divide(
                    BigDecimal.valueOf(qualified),
                    ENERGY_PER_CYCLE_SCALE,
                    RoundingMode.HALF_EVEN
                )
            );
        } else {
            item.putNull("energyPerCycleKWh");
        }
        item.put("cycleCoverage", DashboardCoverage.of(qualified, completed).name());
        return energyReads;
    }

    private static boolean completedInside(OperationalFact fact, Frame period) {
        return (
            fact.completeness() == OperationalFactCompleteness.COMPLETED &&
            fact.endAt() != null &&
            !fact.startAt().isBefore(period.from()) &&
            !fact.endAt().isAfter(period.to())
        );
    }

    /** Two periods are comparable only when both are complete and observed for the same time. */
    void compare(JsonNode operations, JsonNode baseline) {
        for (var current : operations) {
            for (var previous : baseline) {
                if (current.path("deviceId").equals(previous.path("deviceId"))) {
                    var uptime = current.path("uptime");
                    var previousUptime = previous.path("uptime");
                    boolean observedAlike =
                        complete(uptime, previousUptime, "coverage") &&
                        uptime
                            .path("observedSeconds")
                            .equals(previousUptime.path("observedSeconds"));
                    ((ObjectNode) current).set(
                        "uptimeComparison",
                        comparison(observedAlike, uptime, previousUptime, "uptimeRatio")
                    );
                    ((ObjectNode) current).set(
                        "cycleComparison",
                        comparison(
                            complete(current, previous, "cycleCoverage"),
                            current,
                            previous,
                            "energyPerCycleKWh"
                        )
                    );
                }
            }
        }
    }

    private static boolean complete(JsonNode current, JsonNode previous, String coverage) {
        return (
            DashboardCoverage.COMPLETE.matches(current.path(coverage)) &&
            DashboardCoverage.COMPLETE.matches(previous.path(coverage))
        );
    }

    private JsonNode comparison(
        boolean comparable,
        JsonNode current,
        JsonNode previous,
        String field
    ) {
        return mapper.valueToTree(
            Comparison.of(
                comparable ? current.path(field).asDouble() : null,
                comparable ? previous.path(field).asDouble() : null
            )
        );
    }

    private <T> List<T> list(JsonNode values, Class<T> type) {
        return mapper.convertValue(
            values,
            mapper.getTypeFactory().constructCollectionType(List.class, type)
        );
    }
}
