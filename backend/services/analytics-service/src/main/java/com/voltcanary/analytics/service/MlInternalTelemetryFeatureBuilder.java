package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlCanonicalMetricRow;
import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.ml.FeatureVectorContract;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MlInternalTelemetryFeatureBuilder {

    private final MlFeatureTemplateAppender templateAppender;

    public MlFeatureGeneration generate(
        MlDatasetVersion datasetVersion,
        MlFeatureConfig config,
        FeatureVectorContract contract,
        MlFeatureInputs inputs
    ) {
        List<MlCanonicalMetricRow> rows = inputs
            .internalRows()
            .stream()
            .sorted(
                Comparator.comparing((MlCanonicalMetricRow row) ->
                    row.getDeviceId() == null ? "" : row.getDeviceId().toString()
                )
                    .thenComparing(row ->
                        row.getVirtualDeviceKey() == null ? "" : row.getVirtualDeviceKey()
                    )
                    .thenComparing(MlCanonicalMetricRow::getCanonicalMetricName)
                    .thenComparing(MlCanonicalMetricRow::getTimestamp)
            )
            .toList();

        var partitions = MlFeaturePartitions.assign(
            datasetVersion,
            rows,
            MlCanonicalMetricRow::getId,
            MlCanonicalMetricRow::getTimestamp,
            row ->
                row.getDeviceId() == null ? row.getVirtualDeviceKey() : row.getDeviceId().toString()
        );
        Map<String, List<MlCanonicalMetricRow>> groups = rows
            .stream()
            .collect(
                Collectors.groupingBy(
                    row -> internalEntityId(row) + "|" + row.getCanonicalMetricName(),
                    LinkedHashMap::new,
                    Collectors.toList()
                )
            );
        MlFeatureLabelLookup labels = MlFeatureLabelLookup.from(inputs.labels());

        List<MlFeatureRowData> featureRows = new ArrayList<>();
        for (List<MlCanonicalMetricRow> groupRows : groups.values()) {
            featureRows.addAll(rows(groupRows, config, labels, partitions));
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("sourceType", datasetVersion.getSourceType().name());
        schema.put(
            "contract",
            contract.metadata(config.featureSetVersion(), config.codeConfigVersion(), "", "")
        );
        schema.put("groupCount", groups.size());
        return new MlFeatureGeneration(featureRows.size(), 0, schema, featureRows);
    }

    /** The feature rows of one device and metric in the order of time. */
    private List<MlFeatureRowData> rows(
        List<MlCanonicalMetricRow> groupRows,
        MlFeatureConfig config,
        MlFeatureLabelLookup labels,
        Map<UUID, String> partitions
    ) {
        List<MlFeatureRowData> featureRows = new ArrayList<>();
        double observedSum = 0;
        for (int index = 0; index < groupRows.size(); index++) {
            MlCanonicalMetricRow row = groupRows.get(index);
            observedSum += row.getNumericValue();
            double baselineMean = observedSum / (index + 1);
            Map<String, Object> features = new LinkedHashMap<>();
            features.put("deviceKey", internalEntityId(row));
            features.put("metricName", row.getCanonicalMetricName());
            features.put("timestamp", row.getTimestamp().toString());
            MlSeriesFeatures.append(
                features,
                config,
                new MlSeriesFeatures.Sample(
                    groupRows
                        .subList(Math.max(0, index - config.rollingWindowSize() + 1), index + 1)
                        .stream()
                        .mapToDouble(MlCanonicalMetricRow::getNumericValue)
                        .toArray(),
                    baselineMean,
                    index == 0 ? row.getTimestamp() : groupRows.get(index - 1).getTimestamp(),
                    row.getTimestamp()
                )
            );
            if (config.enabledFeatureFamilies().contains("device_context")) {
                features.put("deviceType", row.getDeviceType());
                features.put(
                    "metricSchemaId",
                    row.getCanonicalMetricName() + ":" + nullToBlank(row.getCanonicalUnit())
                );
            }
            templateAppender.addTemplateFeatures(
                features,
                config,
                row.getDeviceType(),
                row.getCanonicalMetricName(),
                row.getNumericValue(),
                baselineMean
            );
            featureRows.add(
                new MlFeatureRowData(
                    row.getDeviceId(),
                    row.getVirtualDeviceKey(),
                    row.getDeviceType(),
                    row.getTimestamp(),
                    config.horizonDays(),
                    internalEntityId(row) + "|" + row.getCanonicalMetricName(),
                    features,
                    labels.valuesFor(
                        row.getDeviceId(),
                        row.getExternalDeviceKey(),
                        row.getMetricName(),
                        row.getTimestamp(),
                        config.horizonDays()
                    ),
                    partitions.get(row.getId()),
                    Map.of(
                        "source",
                        "ml_canonical_metric_rows",
                        "canonicalRowId",
                        row.getId().toString(),
                        "sourceType",
                        row.getSourceType().name()
                    ),
                    qualityFlags(row)
                )
            );
        }
        return featureRows;
    }

    private String internalEntityId(MlCanonicalMetricRow row) {
        if (row.getDeviceId() != null) {
            return row.getDeviceId().toString();
        }
        if (row.getVirtualDeviceKey() != null && !row.getVirtualDeviceKey().isBlank()) {
            return row.getVirtualDeviceKey();
        }
        return row.getExternalDeviceKey();
    }

    private List<String> qualityFlags(MlCanonicalMetricRow row) {
        if (
            row.getQualityFlags() == null ||
            row.getQualityFlags().isBlank() ||
            "[]".equals(row.getQualityFlags())
        ) {
            return List.of();
        }
        return List.of(row.getQualityFlags());
    }

    private String nullToBlank(String value) {
        return value == null ? "" : value;
    }
}
