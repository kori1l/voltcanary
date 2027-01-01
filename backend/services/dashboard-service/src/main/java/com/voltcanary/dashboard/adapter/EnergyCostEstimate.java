package com.voltcanary.dashboard.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.common.business.EnergyTariff;
import com.voltcanary.dashboard.domain.DashboardCoverage;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

/** Cost of one period: every tariff interval is priced on its own and an unknown part stays unknown. */
@RequiredArgsConstructor
final class EnergyCostEstimate {

    private static final int MAX_TARIFF_INTERVALS = 32;
    private static final int MIN_FRACTION_DIGITS = 0;
    private static final String ROUNDING_POLICY = "SUM_EXACT_DECIMALS_THEN_CURRENCY_HALF_EVEN";

    private final ObjectMapper mapper;

    /** Exact sum over the priced intervals. */
    private static final class Total {

        private BigDecimal amount = BigDecimal.ZERO;
        private String currency;
        private boolean known;
        private boolean partial;
        private boolean mixedCurrencies;

        private void add(BigDecimal value, String nextCurrency, boolean complete) {
            if (currency != null && !currency.equals(nextCurrency)) {
                mixedCurrencies = true;
            }
            currency = nextCurrency;
            amount = amount.add(value);
            known = true;
            partial |= !complete;
        }

        private DashboardCoverage coverage() {
            if (mixedCurrencies) {
                return DashboardCoverage.MIXED_CURRENCY;
            }
            if (!known) {
                return DashboardCoverage.UNKNOWN;
            }
            return partial ? DashboardCoverage.PARTIAL : DashboardCoverage.COMPLETE;
        }
    }

    ObjectNode estimate(
        ReadRequest request,
        JsonNode tariffSource,
        Function<ReadRequest, JsonNode> energy
    ) {
        List<EnergyTariff> tariffs = mapper.convertValue(
            tariffSource.path("tariffs"),
            mapper.getTypeFactory().constructCollectionType(List.class, EnergyTariff.class)
        );
        var estimate = mapper
            .createObjectNode()
            .put("label", "Estimate")
            .put("fixedFeesExcluded", true)
            .put("exchangeExcluded", true)
            .put("billing", false);
        ArrayNode segments = estimate.putArray("segments");
        var total = new Total();
        List<Instant> edges = boundaries(tariffs, request.time().from(), request.time().to());
        for (int i = 1; i < edges.size(); i++) {
            segment(
                segments
                    .addObject()
                    .put("from", edges.get(i - 1).toString())
                    .put("to", edges.get(i).toString()),
                tariff(tariffs, edges.get(i - 1), edges.get(i)),
                EnergyIntervals.of(request, edges.get(i - 1), edges.get(i)),
                energy,
                total
            );
        }
        estimate.put("coverage", total.coverage().name());
        if (total.mixedCurrencies || !total.known) {
            estimate.putNull("amount").putNull("currency");
        } else {
            estimate
                .put("currency", total.currency)
                .put("amount", rounded(total.amount, total.currency));
        }
        return estimate.put("roundingPolicy", ROUNDING_POLICY);
    }

    /** Moments inside the period at which the valid tariff can change. */
    private static List<Instant> boundaries(List<EnergyTariff> tariffs, Instant from, Instant to) {
        TreeSet<Instant> boundaries = new TreeSet<>(List.of(from, to));
        for (var tariff : tariffs) {
            for (Instant change : Arrays.asList(
                tariff.archivedAt(),
                tariff.effectiveFrom(),
                tariff.effectiveTo()
            )) {
                if (change != null && change.isAfter(from) && change.isBefore(to)) {
                    boundaries.add(change);
                }
            }
        }
        if (boundaries.size() > MAX_TARIFF_INTERVALS + 1) {
            throw new DashboardFailure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "At most " + MAX_TARIFF_INTERVALS + " tariff intervals are supported per read"
            );
        }
        return List.copyOf(boundaries);
    }

    /** Latest version of the only tariff that covers the whole interval; null when there is none. */
    private static EnergyTariff tariff(List<EnergyTariff> tariffs, Instant from, Instant to) {
        var active = tariffs
            .stream()
            .filter(
                t ->
                    (!t.archived() || (t.archivedAt() != null && !t.archivedAt().isBefore(to))) &&
                    !t.effectiveFrom().isAfter(from) &&
                    !t.effectiveTo().isBefore(to)
            )
            .sorted(Comparator.comparingInt(EnergyTariff::version).reversed())
            .toList();
        if (active.isEmpty()) {
            return null;
        }
        EnergyTariff latest = active.getFirst();
        if (active.stream().anyMatch(t -> !t.tariffId().equals(latest.tariffId()))) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Tariff intervals overlap"
            );
        }
        return latest;
    }

    private static void segment(
        ObjectNode segment,
        EnergyTariff tariff,
        ReadRequest interval,
        Function<ReadRequest, JsonNode> energy,
        Total total
    ) {
        if (tariff == null) {
            total.partial = true;
            segment.put("state", CostSegmentGap.MISSING_TARIFF.name());
            return;
        }
        JsonNode period = energy.apply(interval).path("period");
        segment
            .put("tariffId", tariff.tariffId().toString())
            .put("tariffVersion", tariff.version())
            .put("currency", tariff.currency())
            .put("ratePerKWh", tariff.ratePerKWh())
            .put("taxesIncluded", tariff.taxesIncluded());
        segment.set("energyProvenance", period);
        if (!period.path("energyKWh").isNumber()) {
            total.partial = true;
            segment.put("state", CostSegmentGap.UNKNOWN_ENERGY.name());
            return;
        }
        BigDecimal kwh = period.path("energyKWh").decimalValue();
        if (kwh.signum() < 0) {
            throw new DashboardFailure(
                DashboardFailureCode.INVALID_READ_RESPONSE,
                "Negative qualified energy"
            );
        }
        BigDecimal amount = kwh.multiply(tariff.ratePerKWh());
        total.add(
            amount,
            tariff.currency(),
            DashboardCoverage.COMPLETE.matches(period.path("coverage"))
        );
        segment.put("amount", amount).put("state", period.path("coverage").asText());
    }

    private static BigDecimal rounded(BigDecimal amount, String currency) {
        return amount.setScale(
            Math.max(
                MIN_FRACTION_DIGITS,
                Currency.getInstance(currency).getDefaultFractionDigits()
            ),
            RoundingMode.HALF_EVEN
        );
    }
}
