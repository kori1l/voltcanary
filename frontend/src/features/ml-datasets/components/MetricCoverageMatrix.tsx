import {
  MlMetricSelectionMode,
  type MlDatasetWorkbenchPreviewResponse,
} from "../../../analytics/mlDatasetPreviewContract";
import { Trans, useTranslation } from "react-i18next";
import {
  type DatasetWorkbenchDraft,
  DatasetWorkbenchPreviewStatus,
} from "../model/datasetWorkbench.types";
import {
  formatNumber,
  formatPercent,
  formatSeconds,
  humanizeFeatureName,
  metricStatusReason,
  statusLabel,
  workbenchStatusClass,
} from "../model/datasetWorkbenchFormat";

export function MetricCoverageMatrix({
  draft,
  preview,
  previewStatus,
  staleMetrics,
  onPatch,
}: {
  draft: DatasetWorkbenchDraft;
  preview: MlDatasetWorkbenchPreviewResponse | null;
  previewStatus: DatasetWorkbenchPreviewStatus;
  staleMetrics: string[];
  onPatch: (patch: Partial<DatasetWorkbenchDraft>, affectsPreview?: boolean) => void;
}) {
  const { t } = useTranslation();
  const metrics = preview?.availableMetrics ?? [];

  return (
    <section
      className="workbench-section workbench-metric-section"
      aria-labelledby="workbench-metrics-title"
    >
      <div className="workbench-section-header">
        <div>
          <h3 id="workbench-metrics-title">{t("features.metricCoverage")}</h3>
          <span>
            <Trans
              i18nKey="features.previewMetricsSelected"
              values={{ value0: metrics.length, value1: draft.selectedMetrics.length }}
            />
          </span>
        </div>
        <fieldset className="workbench-segment" aria-label={t("features.metricSelectionMode")}>
          <label>
            <input
              checked={draft.metricSelectionMode === MlMetricSelectionMode.COMMON}
              name="metric-selection-mode"
              onChange={() =>
                onPatch({ metricSelectionMode: MlMetricSelectionMode.COMMON, selectedMetrics: [] })
              }
              type="radio"
            />{" "}
            {t("features.commonMetrics")}
          </label>
          <label>
            <input
              checked={draft.metricSelectionMode === MlMetricSelectionMode.ALL_AVAILABLE}
              name="metric-selection-mode"
              onChange={() =>
                onPatch({
                  metricSelectionMode: MlMetricSelectionMode.ALL_AVAILABLE,
                  selectedMetrics: [],
                })
              }
              type="radio"
            />{" "}
            {t("features.allAvailableWithCoverage")}
          </label>
        </fieldset>
      </div>

      {previewStatus === DatasetWorkbenchPreviewStatus.IDLE && (
        <div className="empty-state">{t("features.runPreviewToDiscoverRealTelemetryMetrics")}</div>
      )}
      {previewStatus === DatasetWorkbenchPreviewStatus.LOADING && (
        <div className="empty-state">{t("features.loadingPreviewMetrics")}</div>
      )}
      {previewStatus === DatasetWorkbenchPreviewStatus.ERROR && (
        <div className="empty-state">
          {t("features.metricCoverageIsUnavailableUntilPreviewSucceeds")}
        </div>
      )}
      {previewStatus === DatasetWorkbenchPreviewStatus.STALE && (
        <div className="warning-message">
          {t("features.previewMetricsAreStaleRefreshPreviewBeforeCreating")}
        </div>
      )}
      {staleMetrics.length > 0 && (
        <div className="warning-message">
          {t("features.unavailableMetricsInDraft")} {staleMetrics.join(", ")}
        </div>
      )}

      {preview && metrics.length === 0 ? (
        <div className="empty-state">
          {t("features.selectedDevicesExposeNoTelemetryMetricsInThePreviewScope")}
        </div>
      ) : null}

      {metrics.length > 0 ? (
        <div className="workbench-metric-table" aria-label={t("features.metricSelector")}>
          <div className="workbench-metric-head">
            <span>{t("devices.metric")}</span>
            <span>{t("app.devices2")}</span>
            <span>{t("features.coverage")}</span>
            <span>{t("features.samples")}</span>
            <span>{t("features.maxGap")}</span>
            <span>{t("features.quality3")}</span>
            <span>{t("devices.status")}</span>
          </div>
          {metrics.map((metric) => {
            const checked = draft.selectedMetrics.includes(metric.metricName);
            return (
              <label className="workbench-metric-row" key={metric.metricName}>
                <span className="workbench-metric-name">
                  <input
                    checked={checked}
                    onChange={(event) => {
                      const selectedMetrics = event.target.checked
                        ? [...draft.selectedMetrics, metric.metricName]
                        : draft.selectedMetrics.filter((item) => item !== metric.metricName);
                      onPatch({
                        selectedMetrics,
                        focusedMetric:
                          event.target.checked && !draft.focusedMetric
                            ? metric.metricName
                            : draft.focusedMetric,
                      });
                    }}
                    type="checkbox"
                  />
                  <span>
                    <strong>{metric.displayName || humanizeFeatureName(metric.metricName)}</strong>
                    <small>
                      {metric.metricName} / {metric.canonicalMetricName}
                      {metric.unit ? ` / ${metric.unit}` : ""}
                    </small>
                  </span>
                </span>
                <span>
                  {metric.devicesWithMetric}/{metric.selectedDeviceCount}
                </span>
                <span>{formatPercent(metric.coverageRatio)}</span>
                <span>{formatNumber(metric.sampleCount)}</span>
                <span>{formatSeconds(metric.maxSamplingGapSeconds)}</span>
                <span>
                  <Trans
                    i18nKey="features.invalid3"
                    values={{
                      value0:
                        metric.duplicateTimestampRate > 0
                          ? t("features.valueDuplicates", {
                              value0: formatPercent(metric.duplicateTimestampRate),
                            })
                          : t("features.clean"),
                      value1: metric.nonFiniteImpossibleValueCount,
                    }}
                  />
                </span>
                <span
                  className={`workbench-status-pill ${workbenchStatusClass(metric.status)}`}
                  title={metricStatusReason(metric)}
                >
                  {statusLabel(metric.status)}
                </span>
              </label>
            );
          })}
        </div>
      ) : null}

      {metrics.length > 0 ? (
        <label className="workbench-focused-metric">
          {t("features.focusedMetric")}{" "}
          <select
            value={draft.focusedMetric}
            onChange={(event) => onPatch({ focusedMetric: event.target.value })}
          >
            <option value="">{t("features.coverageDensity")}</option>
            {metrics.map((metric) => (
              <option key={metric.metricName} value={metric.metricName}>
                {metric.displayName || metric.metricName}
              </option>
            ))}
          </select>
        </label>
      ) : null}
    </section>
  );
}
