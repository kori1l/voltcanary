package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import com.voltcanary.common.business.dashboard.DashboardScopePolicy;
import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.RuntimeContext;
import com.voltcanary.dashboard.contract.QueryTypes.Scope;
import com.voltcanary.dashboard.contract.QueryTypes.Time;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.WidgetType;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WidgetQueryDecoder {

    private static final int DEFAULT_ROWS = 20;
    private static final int UNSPECIFIED_ROWS = 0;
    private static final int SINGLE_VEHICLE = 1;
    private static final int MAX_FLEET_VEHICLES = 20;
    private static final int MAX_SOURCE_ID_CHARACTERS = 255;
    private static final long MIN_CADENCE_SECONDS = 1;
    private static final Duration MAX_CADENCE = Duration.ofDays(1);
    private static final int MAX_MATRIX_COLUMNS = 8;
    private static final int MAX_DATA_FIELD_KEY_CHARACTERS = 100;
    private static final String VARIABLE_METRIC_PREFIX = "var_";
    private static final Pattern DEVICE_TYPE_KEY = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_]{0," + (DashboardScopePolicy.MAX_METADATA_KEY_CHARACTERS - 1) + "}"
    );
    private static final Pattern DATA_FIELD_KEY = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.]{0," + (MAX_DATA_FIELD_KEY_CHARACTERS - 1) + "}"
    );

    private final ObjectMapper mapper;

    public Scope scope(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return Scope.all();
        }
        Scope parsed = decode(value, Scope.class, "scope");
        if (
            (parsed.deviceIds() != null && parsed.deviceIds().contains(null)) ||
            (parsed.locationIds() != null && parsed.locationIds().contains(null)) ||
            (parsed.deviceTypes() != null &&
                parsed
                    .deviceTypes()
                    .stream()
                    .anyMatch(item -> item == null || !DEVICE_TYPE_KEY.matcher(item).matches())) ||
            (parsed.locationTags() != null &&
                parsed
                    .locationTags()
                    .stream()
                    .anyMatch(
                        item ->
                            item == null ||
                            item.isBlank() ||
                            item.length() > DashboardScopePolicy.MAX_METADATA_KEY_CHARACTERS
                    ))
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Scope contains an invalid resource or metadata key",
                "scope"
            );
        }
        Scope normalized = new Scope(
            parsed.mode() == null ? DashboardScopeMode.DYNAMIC : parsed.mode(),
            parsed.deviceIds() == null
                ? java.util.Set.of()
                : new java.util.TreeSet<>(parsed.deviceIds()),
            parsed.locationIds() == null
                ? java.util.Set.of()
                : new java.util.TreeSet<>(parsed.locationIds()),
            parsed.includeSubtree(),
            parsed.deviceTypes() == null
                ? java.util.Set.of()
                : new java.util.TreeSet<>(parsed.deviceTypes()),
            parsed.locationTags() == null
                ? java.util.Set.of()
                : new java.util.TreeSet<>(parsed.locationTags()),
            parsed.workspaceId(),
            parsed.accountId()
        );
        if ((normalized.workspaceId() == null) != (normalized.accountId() == null)) throw failure(
            DashboardFailureCode.VALIDATION_ERROR,
            "Workspace binding requires an associated account",
            "scope"
        );
        if (
            normalized.deviceIds().size() >
                com.voltcanary.common.security.ResourceAuthorizationPolicy.MAX_DEVICES_PER_DECISION ||
            normalized.locationIds().size() > DashboardScopePolicy.MAX_LOCATION_IDS ||
            normalized.deviceTypes().size() > DashboardScopePolicy.MAX_DEVICE_TYPES ||
            normalized.locationTags().size() > DashboardScopePolicy.MAX_LOCATION_TAGS ||
            (normalized.mode() == DashboardScopeMode.FIXED &&
                normalized.deviceIds().isEmpty() &&
                normalized.locationIds().isEmpty())
        ) {
            throw failure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Invalid or oversized resource binding",
                "scope"
            );
        }
        return normalized;
    }

    public RuntimeContext runtime(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return new RuntimeContext(Scope.all(), Time.defaultTime());
        }
        RuntimeContext parsed = decode(value, RuntimeContext.class, "runtimeContext");
        return new RuntimeContext(
            scope(value.get("scope")),
            parsed.time() == null ? Time.defaultTime() : parsed.time()
        );
    }

    public Config config(Widget widget, Manifest manifest) {
        requireExplicitMeters(widget);
        Config parsed = parse(widget);
        if (widget.kind().showsPositions()) requirePositionSources(widget, parsed);
        List<QueryTypes.Series> series = parsed.series() == null ? List.of() : parsed.series();
        int rows = parsed.rows() == UNSPECIFIED_ROWS ? DEFAULT_ROWS : parsed.rows();
        requireBounds(parsed, manifest, rows, series.size());
        requireRegisteredKeys(parsed, manifest);
        requireSeriesKeys(series);
        requireColumns(parsed);
        return new Config(
            parsed.metric(),
            parsed.unit(),
            parsed.reducer(),
            parsed.time(),
            parsed.compare(),
            rows,
            parsed.offset(),
            parsed.freshnessPolicy(),
            parsed.cadenceSeconds(),
            parsed.incidentMode(),
            series,
            parsed.columns() == null ? List.of() : parsed.columns(),
            parsed.independentMetersConfirmed(),
            parsed.sourceId(),
            parsed.vehicleSources()
        );
    }

    private void requireExplicitMeters(Widget widget) {
        if (
            widget.query() != null &&
            widget.query().has("independentMetersConfirmed") &&
            !widget.query().path("independentMetersConfirmed").isBoolean()
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Meter independence must be an explicit boolean",
                "independentMetersConfirmed"
            );
        }
    }

    private Config parse(Widget widget) {
        return widget.query() == null || widget.query().isNull()
            ? new Config(
                  null,
                  null,
                  null,
                  null,
                  null,
                  DEFAULT_ROWS,
                  DashboardReadPolicy.MIN_OFFSET,
                  null,
                  null,
                  null,
                  List.of(),
                  List.of()
              )
            : decode(widget.query(), Config.class, "query");
    }

    private void requirePositionSources(Widget widget, Config parsed) {
        WidgetType type = widget.kind();
        Scope binding = scope(widget.binding());
        if (
            type != WidgetType.VEHICLE_MAP &&
            (binding.deviceIds().size() != SINGLE_VEHICLE ||
                parsed.vehicleSources() != null ||
                widget.presentation() == null ||
                !DATA_FIELD_KEY.matcher(
                    widget.presentation().path("vehicleField").asText()
                ).matches())
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Vehicle field widgets require one vehicle, one source and a field key",
                "query"
            );
        }
        boolean fleet = parsed.vehicleSources() != null;
        boolean validSources = fleet
            ? parsed.sourceId() == null &&
              parsed.vehicleSources().keySet().equals(binding.deviceIds()) &&
              parsed
                  .vehicleSources()
                  .values()
                  .stream()
                  .allMatch(
                      source ->
                          source != null &&
                          !source.isBlank() &&
                          source.length() <= MAX_SOURCE_ID_CHARACTERS
                  )
            : binding.deviceIds().size() == SINGLE_VEHICLE &&
              parsed.sourceId() != null &&
              !parsed.sourceId().isBlank() &&
              parsed.sourceId().length() <= MAX_SOURCE_ID_CHARACTERS;
        if (
            binding.mode() != DashboardScopeMode.FIXED ||
            binding.deviceIds().isEmpty() ||
            binding.deviceIds().size() > MAX_FLEET_VEHICLES ||
            !binding.locationIds().isEmpty() ||
            !validSources ||
            parsed.metric() != null ||
            parsed.reducer() != null ||
            parsed.unit() != null ||
            parsed.compare() != null ||
            parsed.offset() != DashboardReadPolicy.MIN_OFFSET
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Vehicle map requires fixed vehicles with explicit sources, without reducers or comparison",
                "query"
            );
        }
    }

    private void requireBounds(Config parsed, Manifest manifest, int rows, int seriesCount) {
        if (
            rows < DashboardReadPolicy.MIN_ROWS ||
            rows > manifest.maxRows() ||
            parsed.offset() < DashboardReadPolicy.MIN_OFFSET ||
            parsed.offset() > DashboardReadPolicy.MAX_OFFSET ||
            seriesCount > manifest.maxSeries() ||
            (parsed.cadenceSeconds() != null &&
                (parsed.cadenceSeconds() < MIN_CADENCE_SECONDS ||
                    parsed.cadenceSeconds() > MAX_CADENCE.toSeconds()))
        ) {
            throw failure(
                DashboardFailureCode.LIMIT_EXCEEDED,
                "Widget exceeds row/series/cadence bounds",
                "query"
            );
        }
    }

    private void requireRegisteredKeys(Config parsed, Manifest manifest) {
        if (parsed.reducer() != null && !manifest.reducers().contains(parsed.reducer())) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Reducer is unsupported by this widget",
                "reducer"
            );
        }
        if (parsed.unit() != null && !manifest.units().contains(parsed.unit())) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unit is unsupported by this widget",
                "unit"
            );
        }
        if (parsed.metric() != null && !DATA_FIELD_KEY.matcher(parsed.metric()).matches()) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Metric must be a registered key",
                "metric"
            );
        }
    }

    private void requireSeriesKeys(List<QueryTypes.Series> series) {
        if (
            series
                .stream()
                .anyMatch(
                    item ->
                        item == null ||
                        item.deviceId() == null ||
                        item.metric() == null ||
                        !DATA_FIELD_KEY.matcher(item.metric()).matches()
                )
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Series require an owned device and a metric key",
                "series"
            );
        }
        if (
            series
                .stream()
                .anyMatch(
                    item ->
                        (item.variableId() != null &&
                            (item.dataSourceId() == null ||
                                !item
                                    .metric()
                                    .equals(
                                        VARIABLE_METRIC_PREFIX +
                                            item.variableId().toString().replace("-", "")
                                    ))) ||
                        (item.variableId() == null &&
                            (item.dataSourceId() != null ||
                                item.metric().startsWith(VARIABLE_METRIC_PREFIX)))
                )
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Variable series require an explicit variable and source",
                "series"
            );
        }
    }

    private void requireColumns(Config parsed) {
        if (
            parsed.columns() != null &&
            (parsed.columns().size() > MAX_MATRIX_COLUMNS ||
                parsed.columns().stream().anyMatch(java.util.Objects::isNull))
        ) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unsupported matrix columns",
                "columns"
            );
        }
    }

    private <T> T decode(JsonNode value, Class<T> type, String field) {
        try {
            return mapper
                .readerFor(type)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .with(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .readValue(value);
        } catch (IOException | IllegalArgumentException exception) {
            throw failure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unsupported typed fields or values",
                field
            );
        }
    }

    private DashboardFailure failure(DashboardFailureCode code, String message, String field) {
        return new DashboardFailure(code, message, field);
    }
}
