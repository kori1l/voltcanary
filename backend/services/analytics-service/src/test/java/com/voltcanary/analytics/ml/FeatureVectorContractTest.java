package com.voltcanary.analytics.ml;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.voltcanary.analytics.domain.MlModelFamily;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeatureVectorContractTest {

    private static final int HORIZON_DAYS = 14;

    /** A model stores the hash of its contract, so another process has to compute the same one. */
    @Test
    void requiredColumnsAndTheirHashDoNotDependOnTheProcess() {
        var contract = FeatureVectorContract.forConfig(
            MlModelFamily.FAILURE_PREDICTION.name(),
            HORIZON_DAYS,
            null,
            null,
            List.of(
                "device_context",
                "missing_data",
                "maintenance",
                "drift",
                "trend",
                "rolling_stats"
            )
        );

        assertEquals(
            List.of(
                "deviceKey",
                "metricName",
                "timestamp",
                "rollingMean",
                "rollingStddev",
                "trendSlope",
                "ewmaValue",
                "cusumPositive",
                "cusumNegative",
                "daysSinceMaintenance",
                "daysUntilPlannedMaintenance",
                "samplingGapSeconds",
                "deviceType",
                "applianceLoadRatio"
            ),
            contract.requiredColumns()
        );
        assertEquals(
            "sha256:2ee65aa2cf417d019ef81cd67143b72573cec40df3f190be0e4769af02801375",
            contract.metadata(null, null, "schema", "config").get("contractMetadataHash")
        );
    }
}
