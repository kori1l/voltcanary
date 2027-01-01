package com.voltcanary.dashboard.query;

import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.ComparisonIntervalBasis;
import com.voltcanary.dashboard.contract.QueryTypes.Compare;
import com.voltcanary.dashboard.contract.QueryTypes.CompareMode;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.contract.QueryTypes.Preset;
import com.voltcanary.dashboard.contract.QueryTypes.Time;
import com.voltcanary.dashboard.contract.QueryTypes.TimeMode;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.springframework.stereotype.Component;

@Component
public class QueryTimeResolver {

    private static final ZoneId DEFAULT_TIMEZONE = ZoneId.of("UTC");
    private static final Duration HOUR_WINDOW = Duration.ofHours(1);
    private static final Duration SIX_HOUR_WINDOW = Duration.ofHours(6);
    private static final Duration DAY_WINDOW = Duration.ofDays(1);
    private static final Duration WEEK_WINDOW = Duration.ofDays(7);
    private static final Duration THIRTY_DAY_WINDOW = Duration.ofDays(30);

    public Frame resolve(Time inherited, Time override, Compare comparison, Instant asOf) {
        boolean local =
            override != null && override.mode() != null && override.mode() != TimeMode.INHERITED;
        Time dashboard = inherited == null ? Time.defaultTime() : inherited;
        Time selected = local ? override : dashboard;
        ZoneId zone;
        try {
            zone = selected.timezone() == null ? DEFAULT_TIMEZONE : ZoneId.of(selected.timezone());
        } catch (DateTimeException exception) {
            throw invalid("Unknown IANA timezone");
        }
        Instant from;
        Instant to = asOf;
        if (selected.mode() == TimeMode.FIXED) {
            from = selected.from();
            to = selected.to();
        } else {
            Preset preset = selected.preset() == null ? Preset.LAST_24_HOURS : selected.preset();
            LocalDate today = asOf.atZone(zone).toLocalDate();
            from = switch (preset) {
                case LAST_1_HOUR -> asOf.minus(HOUR_WINDOW);
                case LAST_6_HOURS -> asOf.minus(SIX_HOUR_WINDOW);
                case LAST_24_HOURS -> asOf.minus(DAY_WINDOW);
                case LAST_7_DAYS -> asOf.minus(WEEK_WINDOW);
                case LAST_30_DAYS -> asOf.minus(THIRTY_DAY_WINDOW);
                case TODAY -> today.atStartOfDay(zone).toInstant();
                case WEEK_TO_DATE -> today
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zone)
                    .toInstant();
                case MONTH_TO_DATE -> today
                    .with(TemporalAdjusters.firstDayOfMonth())
                    .atStartOfDay(zone)
                    .toInstant();
                case NEXT_7_DAYS, NEXT_30_DAYS -> asOf;
            };
            if (preset == Preset.NEXT_7_DAYS || preset == Preset.NEXT_30_DAYS) {
                to = asOf.plus(preset == Preset.NEXT_7_DAYS ? WEEK_WINDOW : THIRTY_DAY_WINDOW);
            }
        }
        requireRange(from, to);
        Instant compareFrom = null;
        Instant compareTo = null;
        ComparisonIntervalBasis basis = ComparisonIntervalBasis.NONE;
        if (
            comparison != null && comparison.mode() != null && comparison.mode() != CompareMode.NONE
        ) {
            if (comparison.mode() == CompareMode.PREVIOUS) {
                compareTo = from;
                compareFrom = from.minus(Duration.between(from, to));
                basis = ComparisonIntervalBasis.PREVIOUS_EQUAL_DURATION;
            } else {
                compareFrom = comparison.from();
                compareTo = comparison.to();
                basis = ComparisonIntervalBasis.MANUAL_EXPLICIT_INTERVAL;
            }
            requireRange(compareFrom, compareTo);
        }
        return new Frame(from, to, asOf, zone.getId(), local, compareFrom, compareTo, basis);
    }

    private void requireRange(Instant from, Instant to) {
        if (
            from == null ||
            to == null ||
            !from.isBefore(to) ||
            Duration.between(from, to).compareTo(DashboardReadPolicy.MAX_TIME_RANGE) > 0
        ) {
            throw invalid(
                "Expected a positive half-open interval of at most " +
                    DashboardReadPolicy.MAX_TIME_RANGE.toDays() +
                    " days"
            );
        }
    }

    private DashboardFailure invalid(String message) {
        return new DashboardFailure(DashboardFailureCode.VALIDATION_ERROR, message, "time");
    }
}
