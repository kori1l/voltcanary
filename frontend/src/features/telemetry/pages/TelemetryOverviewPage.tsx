import { codeLabel } from "../../../shared/codeLabel";
import { CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import { TelemetryAggregationMode } from "../../../telemetry/telemetryEvidenceContract";
import { Trans, useTranslation } from "react-i18next";
import { MetricDetailPanel } from "../components/MetricDetailPanel";
import { MetricGrid } from "../components/MetricGrid";
import { TelemetryToolbar, TelemetryToolbarRange } from "../components/TelemetryToolbar";
import { EventTimeline } from "../components/EventTimeline";
import { mapMetricDetail } from "../model/telemetry.mappers";
import { TelemetryOverviewResponse } from "../model/telemetry.types";

export function TelemetryOverviewPage({
  overview,
  range,
  customFrom,
  customTo,
  showPoints,
  selectedMetricKeys,
  metricSearch,
  openedMetricKey,
  selectedEventId,
  maxDisplayPoints,
  onRangeChange,
  onCustomFromChange,
  onCustomToChange,
  onShowPointsChange,
  onMetricSearchChange,
  onToggleMetric,
  onSelectAll,
  onResetMetrics,
  onClearMetrics,
  onOpenMetric,
  onCloseMetric,
  onSelectEvent,
}: {
  overview: TelemetryOverviewResponse;
  range: TelemetryToolbarRange;
  customFrom: string;
  customTo: string;
  showPoints: boolean;
  selectedMetricKeys: string[];
  metricSearch: string;
  openedMetricKey: string | null;
  selectedEventId: string | null;
  maxDisplayPoints: number;
  onRangeChange: (range: TelemetryToolbarRange) => void;
  onCustomFromChange: (value: string) => void;
  onCustomToChange: (value: string) => void;
  onShowPointsChange: (value: boolean) => void;
  onMetricSearchChange: (value: string) => void;
  onToggleMetric: (metricKey: string) => void;
  onSelectAll: () => void;
  onResetMetrics: () => void;
  onClearMetrics: () => void;
  onOpenMetric: (metricKey: string) => void;
  onCloseMetric: () => void;
  onSelectEvent: (eventId: string) => void;
}) {
  const { t } = useTranslation();
  const selectedMetrics = overview.metrics.filter((metric) =>
    selectedMetricKeys.includes(metric.definition.key),
  );
  const unavailable = selectedMetricKeys.filter(
    (key) => !overview.metrics.some((metric) => metric.definition.key === key),
  );
  const selectedMetricDefinitions = overview.metrics.map((metric) => metric.definition);
  const detail = openedMetricKey
    ? mapMetricDetail(overview, openedMetricKey, selectedEventId)
    : null;
  const rangeLabel = range === CUSTOM_TIME_RANGE ? t("features.customRange") : range;
  const applyDetailRangeSelection = (from: string, to: string) => {
    const fromDate = new Date(from);
    const toDate = new Date(to);
    if (
      !Number.isFinite(fromDate.getTime()) ||
      !Number.isFinite(toDate.getTime()) ||
      fromDate >= toDate
    )
      return;
    onCustomFromChange(toDateTimeLocalValue(fromDate));
    onCustomToChange(toDateTimeLocalValue(toDate));
    onRangeChange(CUSTOM_TIME_RANGE);
  };

  const { lastSampleAt } = overview.health;
  return (
    <section className="panel telemetry-monitoring-panel compact-telemetry-panel">
      {range === CUSTOM_TIME_RANGE &&
      (!Number.isFinite(Date.parse(customFrom)) ||
        !Number.isFinite(Date.parse(customTo)) ||
        Date.parse(customFrom) >= Date.parse(customTo)) ? (
        <p className="error-message" role="alert">
          {t("features.customIntervalEndMustBeAfterStartDisplayedEvidenceBelongs")}
        </p>
      ) : null}
      <div className="compact-telemetry-head">
        <div>
          <h2>{t("features.telemetryMonitoring")}</h2>
          <p>
            <Trans
              i18nKey="features.intervalEvidence2"
              values={{
                value0: codeLabel(overview.health.status),
                value1: overview.health.reason,
              }}
            />
          </p>
        </div>
        <div className="compact-telemetry-meta">
          <span>
            <Trans i18nKey="features.quality4" values={{ value0: overview.health.dataQuality }} />
          </span>
          <span>
            <Trans i18nKey="features.range4" values={{ value0: rangeLabel }} />
          </span>
          <span>
            <Trans
              i18nKey="features.metricsShownAvailable"
              values={{ value0: selectedMetrics.length, value1: overview.metrics.length }}
            />
          </span>
        </div>
      </div>
      {unavailable.length ? (
        <p className="status-note">
          <Trans
            i18nKey="features.selectedMetricsUnavailableInThisResponseSelectionIsPreserved"
            values={{ value0: unavailable.join(", ") }}
          />
        </p>
      ) : null}
      {!selectedMetrics.some((metric) => metric.series.length) ? (
        <p className="status-note">
          {t("features.noSamplesForTheSelectedMetricsAndIntervalChangeThe")}
        </p>
      ) : null}
      {lastSampleAt ? (
        <button
          type="button"
          className="ghost-button"
          onClick={() => {
            const end = new Date(lastSampleAt);
            applyDetailRangeSelection(
              new Date(end.getTime() - 3_600_000).toISOString(),
              new Date(end.getTime() + 60_000).toISOString(),
            );
          }}
        >
          {t("features.showRangeAroundLatestSample")}
        </button>
      ) : null}
      <TelemetryToolbar
        range={range}
        customFrom={customFrom}
        customTo={customTo}
        showPoints={showPoints}
        metrics={selectedMetricDefinitions}
        selectedMetricKeys={selectedMetricKeys}
        metricSearch={metricSearch}
        onRangeChange={onRangeChange}
        onCustomFromChange={onCustomFromChange}
        onCustomToChange={onCustomToChange}
        onShowPointsChange={onShowPointsChange}
        onMetricSearchChange={onMetricSearchChange}
        onToggleMetric={onToggleMetric}
        onSelectAll={onSelectAll}
        onReset={onResetMetrics}
        onClear={onClearMetrics}
      />
      <MetricGrid
        metrics={selectedMetrics}
        events={overview.events}
        range={overview.range}
        showPoints={showPoints}
        maxDisplayPoints={maxDisplayPoints}
        onAnalyze={onOpenMetric}
      />
      <EventTimeline
        events={overview.events}
        incompleteEvidence={overview.metrics.some(
          (metric) =>
            metric.evidence?.aggregationMode === TelemetryAggregationMode.MIN_MAX_ENVELOPE,
        )}
        selectedEventId={selectedEventId}
        onSelectEvent={onSelectEvent}
      />
      {detail ? (
        <MetricDetailPanel
          detail={detail}
          allEvents={overview.events}
          range={overview.range}
          selectedEventId={selectedEventId}
          showPoints={showPoints}
          maxDisplayPoints={maxDisplayPoints * 2}
          rangeLabel={rangeLabel}
          onRangeSelect={applyDetailRangeSelection}
          onSelectEvent={onSelectEvent}
          onClose={onCloseMetric}
        />
      ) : null}
    </section>
  );
}

function toDateTimeLocalValue(date: Date) {
  const offsetMs = date.getTimezoneOffset() * 60 * 1000;
  return new Date(date.getTime() - offsetMs).toISOString().slice(0, 19);
}
