package com.voltcanary.dashboard.query;

import com.voltcanary.common.web.DashboardReadPolicy;
import com.voltcanary.dashboard.contract.ManifestTimeBasis;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.Reducer;
import com.voltcanary.dashboard.domain.WidgetEvidenceKind;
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
            NativeDashboardRows.TYPE,
            "Configured table records",
            WidgetEvidenceKind.CONFIGURED_RECORDS,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.LIVE
        ),
        manifest(
            DashboardRuleMeasure.TYPE,
            "Saved rule window result",
            WidgetEvidenceKind.RULE_WINDOW_RESULT,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.WINDOW
        ),
        manifest(
            "vehicle-value",
            "Vehicle field value",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            SINGLE_DEVICE_DETAIL,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            "vehicle-timeline",
            "Recorded vehicle state history",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            MAX_VEHICLE_DETAIL,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            "vehicle-map",
            "Vehicle movement map",
            WidgetEvidenceKind.POSITIONS,
            List.of(),
            NO_SERIES,
            MAX_VEHICLE_DETAIL,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            "fleet-count",
            "Fleet registration and freshness",
            WidgetEvidenceKind.COUNT,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            "latest-value",
            "Latest measured value",
            WidgetEvidenceKind.VALUE,
            List.of(Reducer.RAW),
            SINGLE_VALUE_SERIES,
            SINGLE_DEVICE_DETAIL,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            "time-series",
            "Measured time series",
            WidgetEvidenceKind.SERIES,
            List.of(Reducer.RAW, Reducer.AVG, Reducer.MIN, Reducer.MAX),
            MAX_CHART_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            "metric-summary",
            "Full measurement summary",
            WidgetEvidenceKind.SUMMARY,
            List.of(Reducer.MIN, Reducer.MAX, Reducer.MEAN, Reducer.P95),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            "incident-list",
            "Incident facts",
            WidgetEvidenceKind.INCIDENTS,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT_OR_CREATED_INTERVAL
        ),
        manifest(
            "maintenance-agenda",
            "Scheduled maintenance",
            WidgetEvidenceKind.MAINTENANCE,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.EXPLICIT_INTERVAL
        ),
        manifest(
            "risk-list",
            "Recorded risk evidence",
            WidgetEvidenceKind.RISK,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            "quality-and-freshness",
            "Measurement quality and age",
            WidgetEvidenceKind.QUALITY,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT_AND_INTERVAL
        ),
        manifest(
            "location-matrix",
            "Single-account location evidence",
            WidgetEvidenceKind.MATRIX,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.COLUMN_TIME_BASIS
        ),
        manifest(
            "prediction-evidence",
            "Recorded prediction evidence",
            WidgetEvidenceKind.PREDICTION,
            List.of(),
            NO_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.SNAPSHOT
        ),
        manifest(
            "context-note",
            "Operator context note",
            WidgetEvidenceKind.NOTE,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.NONE
        ),
        manifest(
            "energy-period",
            "Energy consumption and coverage",
            WidgetEvidenceKind.ENERGY,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            "peak-and-ranking",
            "Energy and recorded equipment peak ranking",
            WidgetEvidenceKind.ENERGY_RANKING,
            List.of(),
            NO_SERIES,
            NO_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            "estimated-cost",
            "Estimated energy cost",
            WidgetEvidenceKind.COST,
            List.of(),
            NO_SERIES,
            DashboardReadPolicy.MAX_DETAIL_DEVICES,
            ManifestTimeBasis.INTERVAL
        ),
        manifest(
            "uptime-or-cycle",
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

    public static boolean configuredEvidence(String type) {
        return NativeDashboardRows.TYPE.equals(type) || DashboardRuleMeasure.TYPE.equals(type);
    }

    public Optional<Manifest> find(String type, int version) {
        return catalog
            .stream()
            .filter(manifest -> manifest.type().equals(type) && manifest.typeVersion() == version)
            .findFirst();
    }

    private Manifest manifest(
        String type,
        String title,
        WidgetEvidenceKind resultType,
        List<Reducer> reducers,
        int series,
        int detail,
        ManifestTimeBasis basis
    ) {
        return new Manifest(
            type,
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
            size(type)
        );
    }

    private QueryTypes.SizeConstraints size(String type) {
        return new QueryTypes.SizeConstraints(
            MIN_GRID_COLUMNS,
            MIN_GRID_COLUMNS,
            MIN_GRID_COLUMNS,
            MIN_GRID_ROWS
        );
    }
}
