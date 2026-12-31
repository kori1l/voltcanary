package com.voltcanary.dashboard.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.dashboard.domain.WidgetEvidenceKind;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class QueryTypes {

    private QueryTypes() {}

    public enum TimeMode {
        INHERITED,
        RELATIVE,
        CALENDAR,
        FIXED,
    }

    public enum Preset {
        LAST_1_HOUR,
        LAST_6_HOURS,
        LAST_24_HOURS,
        LAST_7_DAYS,
        LAST_30_DAYS,
        TODAY,
        WEEK_TO_DATE,
        MONTH_TO_DATE,
        NEXT_7_DAYS,
        NEXT_30_DAYS,
    }

    public enum CompareMode {
        NONE,
        PREVIOUS,
        MANUAL,
    }

    public enum Reducer {
        RAW,
        AVG,
        MIN,
        MAX,
        MEAN,
        P95,
    }

    public enum IncidentMode {
        ACTIVE,
        CREATED,
    }

    public record Scope(
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.DashboardScopeModeJsonDeserializer.class
        )
        DashboardScopeMode mode,
        Set<UUID> deviceIds,
        Set<UUID> locationIds,
        boolean includeSubtree,
        Set<String> deviceTypes,
        Set<String> locationTags,
        UUID workspaceId,
        UUID accountId
    ) {
        public Scope(
            DashboardScopeMode mode,
            Set<UUID> deviceIds,
            Set<UUID> locationIds,
            boolean includeSubtree,
            Set<String> deviceTypes,
            Set<String> locationTags
        ) {
            this(
                mode,
                deviceIds,
                locationIds,
                includeSubtree,
                deviceTypes,
                locationTags,
                null,
                null
            );
        }

        public static Scope all() {
            return new Scope(DashboardScopeMode.ALL, Set.of(), Set.of(), false, Set.of(), Set.of());
        }
    }

    public record Time(TimeMode mode, Preset preset, String timezone, Instant from, Instant to) {
        public static Time defaultTime() {
            return new Time(TimeMode.RELATIVE, Preset.LAST_24_HOURS, "UTC", null, null);
        }
    }

    public record Compare(CompareMode mode, Instant from, Instant to) {}

    public record RuntimeContext(Scope scope, Time time) {}

    public record Config(
        String metric,
        String unit,
        Reducer reducer,
        Time time,
        Compare compare,
        int rows,
        int offset,
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(
            using = com.voltcanary.common.web.DashboardFreshnessPolicyJsonDeserializer.class
        )
        DashboardFreshnessPolicy freshnessPolicy,
        Long cadenceSeconds,
        IncidentMode incidentMode,
        List<Series> series,
        List<MatrixColumn> columns,
        boolean independentMetersConfirmed,
        String sourceId,
        java.util.Map<UUID, String> vehicleSources
    ) {
        public Config(
            String metric,
            String unit,
            Reducer reducer,
            Time time,
            Compare compare,
            int rows,
            int offset,
            DashboardFreshnessPolicy freshnessPolicy,
            Long cadenceSeconds,
            IncidentMode incidentMode,
            List<Series> series,
            List<MatrixColumn> columns,
            boolean independentMetersConfirmed,
            String sourceId
        ) {
            this(
                metric,
                unit,
                reducer,
                time,
                compare,
                rows,
                offset,
                freshnessPolicy,
                cadenceSeconds,
                incidentMode,
                series,
                columns,
                independentMetersConfirmed,
                sourceId,
                null
            );
        }

        public Config(
            String metric,
            String unit,
            Reducer reducer,
            Time time,
            Compare compare,
            int rows,
            int offset,
            DashboardFreshnessPolicy freshnessPolicy,
            Long cadenceSeconds,
            IncidentMode incidentMode,
            List<Series> series,
            List<MatrixColumn> columns,
            boolean independentMetersConfirmed
        ) {
            this(
                metric,
                unit,
                reducer,
                time,
                compare,
                rows,
                offset,
                freshnessPolicy,
                cadenceSeconds,
                incidentMode,
                series,
                columns,
                independentMetersConfirmed,
                null
            );
        }

        public Config(
            String metric,
            String unit,
            Reducer reducer,
            Time time,
            Compare compare,
            int rows,
            int offset,
            DashboardFreshnessPolicy freshnessPolicy,
            Long cadenceSeconds,
            IncidentMode incidentMode,
            List<Series> series,
            List<MatrixColumn> columns
        ) {
            this(
                metric,
                unit,
                reducer,
                time,
                compare,
                rows,
                offset,
                freshnessPolicy,
                cadenceSeconds,
                incidentMode,
                series,
                columns,
                false
            );
        }

        public Config withSeries(List<Series> selected) {
            return new Config(
                metric,
                unit,
                reducer,
                time,
                compare,
                rows,
                offset,
                freshnessPolicy,
                cadenceSeconds,
                incidentMode,
                selected,
                columns,
                independentMetersConfirmed,
                sourceId,
                vehicleSources
            );
        }
    }

    public record Series(UUID deviceId, String metric, UUID variableId, UUID dataSourceId) {
        public Series(UUID deviceId, String metric) {
            this(deviceId, metric, null, null);
        }
    }

    public record Frame(
        Instant from,
        Instant to,
        Instant asOf,
        String timezone,
        boolean override,
        Instant compareFrom,
        Instant compareTo,
        ComparisonIntervalBasis comparisonBasis
    ) {}

    public record Comparison(Double difference, Double percent, ComparisonReason reason) {
        public static Comparison of(Double current, Double baseline) {
            if (
                current == null ||
                baseline == null ||
                !Double.isFinite(current) ||
                !Double.isFinite(baseline)
            ) {
                return new Comparison(null, null, ComparisonReason.UNAVAILABLE_EVIDENCE);
            }
            double difference = current - baseline;
            if (!Double.isFinite(difference)) {
                return new Comparison(null, null, ComparisonReason.NUMERIC_OVERFLOW);
            }
            Double percent = baseline == 0 ? null : (difference / Math.abs(baseline)) * 100;
            if (percent != null && !Double.isFinite(percent)) {
                return new Comparison(difference, null, ComparisonReason.NUMERIC_OVERFLOW);
            }
            return new Comparison(
                difference,
                percent,
                baseline == 0 ? ComparisonReason.ZERO_BASELINE : null
            );
        }
    }

    public record Manifest(
        String type,
        int typeVersion,
        String title,
        WidgetEvidenceKind resultType,
        boolean supported,
        String dependency,
        List<Reducer> reducers,
        List<String> units,
        int maxSeries,
        int maxDetailDevices,
        int maxRows,
        ManifestTimeBasis timeBasis,
        SizeConstraints sizeConstraints
    ) {
        @com.fasterxml.jackson.annotation.JsonProperty("description")
        public String description() {
            return com.voltcanary.dashboard.domain.WidgetCapabilities.description(type);
        }

        @com.fasterxml.jackson.annotation.JsonProperty("capabilities")
        public com.voltcanary.dashboard.domain.WidgetCapabilities.Descriptor capabilities() {
            return com.voltcanary.dashboard.domain.WidgetCapabilities.forType(type);
        }

        @com.fasterxml.jackson.annotation.JsonProperty("visualizations")
        public List<String> visualizations() {
            return com.voltcanary.dashboard.domain.VisualizationCompatibility.choices(type);
        }
    }

    public record SizeConstraints(
        int desktopMinColumns,
        int tabletMinColumns,
        int mobileMinColumns,
        int minRows
    ) {}

    public record Panel(
        String widgetId,
        PanelStatus status,
        JsonNode data,
        String contextHash,
        Frame time,
        int requestedCount,
        int evaluatedCount,
        Instant receivedAt,
        Instant measuredAt,
        JsonNode provenance,
        String errorCode,
        String explanation
    ) {}

    public record Batch(
        UUID dashboardId,
        int revision,
        UUID draftEtag,
        String contextHash,
        Instant asOf,
        Instant returnedAt,
        boolean cached,
        List<Panel> panels,
        java.util.Map<String, JsonNode> scopes
    ) {
        public Batch(
            UUID dashboardId,
            int revision,
            UUID draftEtag,
            String contextHash,
            Instant asOf,
            Instant returnedAt,
            boolean cached,
            List<Panel> panels
        ) {
            this(
                dashboardId,
                revision,
                draftEtag,
                contextHash,
                asOf,
                returnedAt,
                cached,
                panels,
                java.util.Map.of()
            );
        }
    }
}
