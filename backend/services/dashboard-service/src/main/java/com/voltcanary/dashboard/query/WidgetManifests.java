package com.voltcanary.dashboard.query;

import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.ManifestTimeBasis;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.Reducer;
import com.voltcanary.dashboard.domain.WidgetEvidenceKind;
import com.voltcanary.dashboard.domain.WidgetType;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class WidgetManifests {

    private static final int MANIFEST_VERSION = 1;
    private static final int NO_SERIES = 0;
    private static final int NO_DETAIL_DEVICES = 0;
    private static final int SINGLE_DEVICE_DETAIL = 1;
    private static final int SINGLE_VALUE_SERIES = 1;
    private static final int MAX_CHART_SERIES = 8;
    private static final int MAX_VEHICLE_DETAIL = 20;
    private static final int MIN_GRID_COLUMNS = 1;
    private static final int MIN_GRID_ROWS = 1;

    private static final List<String> UNITS = List.of(
        "W",
        "kW",
        "V",
        "A",
        "Wh",
        "kWh",
        "C",
        "°C",
        "F",
        "°F",
        "K",
        "",
        "%",
        "Hz",
        "dBm",
        "mm/s",
        "h",
        "ratio",
        "km/h",
        "deg",
        "s",
        "m/s²",
        "boolean"
    );
    private final List<Manifest> catalog = List.of(
        manifest(
            WidgetType.CONFIGURED_RECORDS,
            "Configured table records",
            WidgetEvidenceKind.CONFIGURED_RECORDS,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.LIVE
        ),
        manifest(
            WidgetType.RULE_WINDOW_RESULT,
            "Saved rule window result",
            WidgetEvidenceKind.RULE_WINDOW_RESULT,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.WINDOW
        ),
        manifest(
            WidgetType.VEHICLE_VALUE,
            "Vehicle field value",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            SINGLE_DEVICE_DETAIL,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            WidgetType.VEHICLE_TIMELINE,
            "Recorded vehicle state history",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            MAX_VEHICLE_DETAIL,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            WidgetType.VEHICLE_MAP,
            "Vehicle movement map",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            MAX_VEHICLE_DETAIL,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            WidgetType.FLEET_COUNT,
            "Fleet registration and freshness",
            WidgetEvidenceKind.COUNT,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            WidgetType.LATEST_VALUE,
            "Latest measured value",
            WidgetEvidenceKind.VALUE,
            List.of(Reducer.RAW),
            SINGLE_VALUE_SERIES,
            SINGLE_DEVICE_DETAIL,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            WidgetType.TIME_SERIES,
            "Measured time series",
            WidgetEvidenceKind.SERIES,
            List.of(Reducer.RAW, Reducer.AVG, Reducer.MIN, Reducer.MAX),
            MAX_CHART_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            WidgetType.METRIC_SUMMARY,
            "Full measurement summary",
            WidgetEvidenceKind.SUMMARY,
            List.of(Reducer.MIN, Reducer.MAX, Reducer.MEAN, Reducer.P95),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            WidgetType.INCIDENT_LIST,
            "Incident facts",
            WidgetEvidenceKind.INCIDENTS,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT_OR_CREATED_INTERVAL
        ),
        manifest(
            WidgetType.MAINTENANCE_AGENDA,
            "Scheduled maintenance",
            WidgetEvidenceKind.MAINTENANCE,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.EXPLICIT_INTERVAL
        ),
        manifest(
            WidgetType.RISK_LIST,
            "Recorded risk evidence",
            WidgetEvidenceKind.RISK,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            WidgetType.QUALITY_AND_FRESHNESS,
            "Measurement quality and age",
            WidgetEvidenceKind.QUALITY,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            WidgetType.LOCATION_MATRIX,
            "Single-account location evidence",
            WidgetEvidenceKind.MATRIX,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.COLUMN_TIME_BASIS
        ),
        manifest(
            WidgetType.PREDICTION_EVIDENCE,
            "Recorded prediction evidence",
            WidgetEvidenceKind.PREDICTION,
            List.of(),
            NO_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            WidgetType.CONTEXT_NOTE,
            "Operator context note",
            WidgetEvidenceKind.NOTE,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.NONE
        ),
        manifest(
            WidgetType.ENERGY_PERIOD,
            "Energy consumption and coverage",
            WidgetEvidenceKind.ENERGY,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            WidgetType.PEAK_AND_RANKING,
            "Energy and recorded equipment peak ranking",
            WidgetEvidenceKind.ENERGY_RANKING,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            WidgetType.ESTIMATED_COST,
            "Estimated energy cost",
            WidgetEvidenceKind.COST,
            List.of(),
            NO_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            WidgetType.UPTIME_OR_CYCLE,
            "Confirmed operational periods",
            WidgetEvidenceKind.OPERATIONS,
            List.of(),
            NO_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.CONFIRMED_INTERVAL
        )
    );

    public List<Manifest> all() {
        return catalog;
    }

    public Optional<Manifest> find(String type, int version) {
        return catalog
            .stream()
            .filter(manifest -> manifest.type().equals(type) && manifest.typeVersion() == version)
            .findFirst();
    }

    private Manifest manifest(
        WidgetType type,
        String title,
        WidgetEvidenceKind resultType,
        List<Reducer> reducers,
        int series,
        int detail,
        ManifestTimeBasis basis
    ) {
        return new Manifest(
            type.wireValue(),
            MANIFEST_VERSION,
            title,
            resultType,
            true,
            null,
            reducers,
            reducers.isEmpty() ? List.of() : UNITS,
            series,
            detail,
            DashboardReadPolicy.MAX_ROWS,
            basis,
            size()
        );
    }

    private QueryTypes.SizeConstraints size() {
        return new QueryTypes.SizeConstraints(
            MIN_GRID_COLUMNS,
            MIN_GRID_COLUMNS,
            MIN_GRID_COLUMNS,
            MIN_GRID_ROWS
        );
    }
}
