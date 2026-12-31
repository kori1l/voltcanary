package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.MlDatasetVersion;
import com.voltcanary.analytics.domain.MlImportedMetricRow;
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
public class MlImportedDatasetFeatureBuilder {

    private final MlFeatureTemplateAppender templateAppender;

    public MlFeatureGeneration generate(
        MlDatasetVersion datasetVersion,
        MlFeatureConfig config,
        FeatureVectorContract contract,
        MlFeatureInputs inputs
    ) {
        List<MlImportedMetricRow> rows = inputs
            .importedRows()
            .stream()
            .sorted(
                Comparator.comparing(MlImportedMetricRow::getExternalDeviceKey)
                    .thenComparing(MlImportedMetricRow::getMetricName)
                    .thenComparing(MlImportedMetricRow::getTimestamp)
                    .thenComparingLong(MlImportedMetricRow::getSourceRowNumber)
            )
            .toList();

        var partitions = MlFeaturePartitions.assign(
            datasetVersion,
            rows,
            MlImportedMetricRow::getId,
            MlImportedMetricRow::getTimestamp,
            row ->
                row.getMatchedDeviceId() == null
                    ? row.getExternalDeviceKey()
                    : row.getMatchedDeviceId().toString()
        );
        Map<String, List<MlImportedMetricRow>> groups = rows
            .stream()
            .collect(
                Collectors.groupingBy(
                    row -> row.getExternalDeviceKey() + "|" + row.getMetricName(),
                    LinkedHashMap::new,
                    Collectors.toList()
                )
            );
        MlFeatureLabelLookup labels = MlFeatureLabelLookup.from(inputs.labels());

        long rejected = 0;
        List<MlFeatureRowData> featureRows = new ArrayList<>();
        for (List<MlImportedMetricRow> groupRows : groups.values()) {
            featureRows.addAll(rows(groupRows, config, labels, partitions));
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("sourceType", datasetVersion.getSourceType().name());
        schema.put(
            "contract",
            contract.metadata(config.featureSetVersion(), config.codeConfigVersion(), "", "")
        );
        schema.put("groupCount", groups.size());
        return new MlFeatureGeneration(featureRows.size(), rejected, schema, featureRows);
    }

    /** The feature rows of one device and metric in the order of time. */
    private List<MlFeatureRowData> rows(
        List<MlImportedMetricRow> groupRows,
        MlFeatureConfig config,
        MlFeatureLabelLookup labels,
        Map<UUID, String> partitions
    ) {
        List<MlFeatureRowData> featureRows = new ArrayList<>();
        double observedSum = 0;
        for (int index = 0; index < groupRows.size(); index++) {
            MlImportedMetricRow row = groupRows.get(index);
            observedSum += row.getNumericValue();
            double baselineMean = observedSum / (index + 1);
            Map<String, Object> features = new LinkedHashMap<>();
            features.put("deviceKey", row.getExternalDeviceKey());
            features.put("metricName", row.getMetricName());
            features.put("timestamp", row.getTimestamp().toString());
            MlSeriesFeatures.append(
                features,
                config,
                new MlSeriesFeatures.Sample(
                    groupRows
                        .subList(Math.max(0, index - config.rollingWindowSize() + 1), index + 1)
                        .stream()
                        .mapToDouble(MlImportedMetricRow::getNumericValue)
                        .toArray(),
                    baselineMean,
                    index == 0 ? row.getTimestamp() : groupRows.get(index - 1).getTimestamp(),
                    row.getTimestamp()
                )
            );
            if (config.enabledFeatureFamilies().contains("label")) {
                features.put("label", row.getLabel() == null ? null : row.getLabel().name());
            }
            templateAppender.addTemplateFeatures(
                features,
                config,
                row.getDeviceType(),
                row.getMetricName(),
                row.getNumericValue(),
                baselineMean
            );
            Map<String, Object> labelValues = labels.valuesFor(
                row.getMatchedDeviceId(),
                row.getExternalDeviceKey(),
                row.getMetricName(),
                row.getTimestamp(),
                config.horizonDays()
            );
            featureRows.add(
                new MlFeatureRowData(
                    row.getMatchedDeviceId(),
                    row.getVirtualDeviceKey(),
                    row.getDeviceType(),
                    row.getTimestamp(),
                    config.horizonDays(),
                    row.getExternalDeviceKey() + "|" + row.getMetricName(),
                    features,
                    labelValues.isEmpty() && row.getLabel() != null
                        ? Map.of("label", row.getLabel().name())
                        : labelValues,
                    partitions.get(row.getId()),
                    Map.of(
                        "source",
                        "ml_imported_metric_rows",
                        "importedFileId",
                        row.getImportedFileId().toString(),
                        "sourceRowNumber",
                        row.getSourceRowNumber()
                    ),
                    List.of()
                )
            );
        }
        return featureRows;
    }
}
