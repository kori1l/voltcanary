import { TelemetryAggregationMode } from "../../../telemetry/telemetryEvidenceContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { Dialog } from "../../../components/Dialog";
import {
  MetricDetailResponse,
  TelemetryEvent,
  TelemetryOverviewResponse,
} from "../model/telemetry.types";
import { formatShortDateTime, formatMetricValue } from "../model/telemetry.utils";
import { CorrelationPanel } from "./CorrelationPanel";
import { EventTimeline } from "./EventTimeline";
import { MetricStatsBar } from "./MetricStatsBar";
import { RecommendationPanel } from "./RecommendationPanel";
import { StatusBadge } from "./StatusBadge";
import { TelemetryChart } from "./TelemetryChart";
import { ThresholdLegend } from "./ThresholdLegend";
import { TelemetryValuesTable } from "./TelemetryValuesTable";

const MILLISECONDS_PER_MINUTE = 60_000;
const LOCAL_DATE_TIME_LENGTH = "YYYY-MM-DDTHH:mm:ss".length;

function localTime(value: string) {
  const date = new Date(value);
  return new Date(date.getTime() - date.getTimezoneOffset() * MILLISECONDS_PER_MINUTE)
    .toISOString()
    .slice(0, LOCAL_DATE_TIME_LENGTH);
}

export function MetricDetailPanel({
  detail,
  allEvents,
  range,
  selectedEventId,
  showPoints,
  maxDisplayPoints,
  rangeLabel,
  onRangeSelect,
  onSelectEvent,
  onClose,
}: {
  detail: MetricDetailResponse;
  allEvents: TelemetryEvent[];
  range: TelemetryOverviewResponse["range"];
  selectedEventId?: string | null;
  showPoints: boolean;
  maxDisplayPoints: number;
  rangeLabel: string;
  onRangeSelect: (from: string, to: string) => void;
  onSelectEvent: (eventId: string) => void;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const [isBrushZoomEnabled, setIsBrushZoomEnabled] = useState(true);
  const lastSample = detail.series[detail.series.length - 1];
  const [exactFrom, setExactFrom] = useState(localTime(range.from));
  const [exactTo, setExactTo] = useState(localTime(range.to));
  useEffect(() => {
    setExactFrom(localTime(range.from));
    setExactTo(localTime(range.to));
  }, [range.from, range.to]);
  const validRange =
    Number.isFinite(Date.parse(exactFrom)) &&
    Number.isFinite(Date.parse(exactTo)) &&
    Date.parse(exactFrom) < Date.parse(exactTo);

  return (
    <Dialog title={detail.metric.name} onClose={onClose} wide>
      <section className="console-metric-detail">
        <div className="section-header">
          <div>
            <div className="telemetry-monitor-title">
              <h2 id="metric-detail-title">{detail.metric.name}</h2>
              <StatusBadge status={detail.status} />
            </div>
            <p>
              <Trans
                i18nKey="features.samples4"
                values={{
                  value0: detail.statistics.samplesCount,
                  value1: rangeLabel,
                  value2: detail.series[0]
                    ? ` - ${formatShortDateTime(detail.series[0].timestamp)}`
                    : "",
                  value3: lastSample
                    ? t("features.toValue", { value0: formatShortDateTime(lastSample.timestamp) })
                    : "",
                }}
              />
            </p>
          </div>
        </div>

        <div className="metric-detail-toolbar" aria-label={t("features.analysisTools")}>
          <span>{rangeLabel}</span>
          <span>
            <Trans
              i18nKey="features.samples5"
              values={{ value0: detail.statistics.samplesCount }}
            />
          </span>
          <span>
            <Trans i18nKey="features.metricEvents2" values={{ value0: detail.events.length }} />
          </span>
          <span>
            <Trans i18nKey="features.totalEvents2" values={{ value0: allEvents.length }} />
          </span>
          <span>{showPoints ? t("features.pointsOn") : t("features.pointsOff")}</span>
          <span>
            <Trans i18nKey="features.displayBudget2" values={{ value0: maxDisplayPoints }} />
          </span>
          <label className="chart-option metric-detail-option">
            <input
              type="checkbox"
              checked={isBrushZoomEnabled}
              onChange={(event) => setIsBrushZoomEnabled(event.target.checked)}
            />
            <span>{t("features.brushZoom")}</span>
          </label>
        </div>

        <TelemetryChart
          evidence={detail.evidence}
          series={detail.series}
          label={detail.metric.name}
          unit={detail.metric.unit}
          range={range}
          threshold={detail.threshold}
          events={allEvents}
          showPoints={showPoints}
          maxDisplayPoints={maxDisplayPoints}
          enableRangeSelection={isBrushZoomEnabled}
          onRangeSelect={onRangeSelect}
          mode="detailed"
        />
        <form
          className="form-grid-two"
          onSubmit={(event) => {
            event.preventDefault();
            if (validRange)
              onRangeSelect(new Date(exactFrom).toISOString(), new Date(exactTo).toISOString());
          }}
        >
          <label>
            {t("features.analyzeFrom")}{" "}
            <input
              type="datetime-local"
              step="1"
              value={exactFrom}
              onInput={(event) => setExactFrom(event.currentTarget.value)}
              onChange={(event) => setExactFrom(event.target.value)}
            />
          </label>
          <label>
            {t("features.analyzeTo")}{" "}
            <input
              type="datetime-local"
              step="1"
              value={exactTo}
              onInput={(event) => setExactTo(event.currentTarget.value)}
              onChange={(event) => setExactTo(event.target.value)}
            />
          </label>
          <small>
            <Trans
              i18nKey="features.exactIntervalInKeyboardAlternativeToBrushSelection"
              values={{ value0: Intl.DateTimeFormat().resolvedOptions().timeZone }}
            />
          </small>
          <button className="ghost-button" disabled={!validRange}>
            {t("features.applyAnalysisInterval")}
          </button>
        </form>
        <p className="muted-text">
          {t("features.measurementsAreRecordedSamplesThresholdsAndRelatedSignalExplanationsAre")}
        </p>

        <MetricStatsBar metric={detail.metric} statistics={detail.statistics} />
        <p>
          <Trans
            i18nKey="features.intervalToUtcIsUsedForLocalTimeControls"
            values={{
              value0: range.from,
              value1: range.to,
              value2: Intl.DateTimeFormat().resolvedOptions().timeZone,
              value3: formatMetricValue(detail.statistics.min, detail.metric.unit),
              value4: detail.evidence?.summary?.minAt
                ? t("features.atValue", { value0: detail.evidence.summary.minAt })
                : "",
              value5: formatMetricValue(detail.statistics.max, detail.metric.unit),
              value6: detail.evidence?.summary?.maxAt
                ? t("features.atValue", { value0: detail.evidence.summary.maxAt })
                : "",
              value7: detail.evidence?.summary
                ? t("features.statisticsCoverAllPersistedSamplesInThisInterval")
                : t("features.statisticsCoverTheReturnedSourcePointsFullIntervalCoverageIs"),
            }}
          />
        </p>
        <p>
          <Trans
            i18nKey="features.sampleQualityImportedBackfillSamplesRetainTheirFlagMissing"
            values={{
              value0: detail.evidence?.qualityCounts
                ? Object.entries(detail.evidence.qualityCounts)
                    .map(([flag, count]) => `${flag}: ${count}`)
                    .join(", ") || t("features.noPersistedSamples")
                : t("aiAgent.unknown"),
            }}
          />
        </p>
        <TelemetryValuesTable
          deviceId={detail.deviceId}
          metric={detail.metric.key}
          unit={detail.metric.unit}
          range={range}
        />

        <div className="metric-detail-layout">
          <ThresholdLegend threshold={detail.threshold} unit={detail.metric.unit} />
          <RecommendationPanel
            summary={detail.analysis?.summary}
            possibleCause={detail.analysis?.possibleCause}
            recommendedAction={detail.analysis?.recommendedAction}
          />
          <CorrelationPanel relatedSignals={detail.relatedSignals} />
        </div>

        <EventTimeline
          events={detail.events}
          incompleteEvidence={
            detail.evidence?.aggregationMode === TelemetryAggregationMode.MIN_MAX_ENVELOPE
          }
          selectedEventId={selectedEventId}
          onSelectEvent={onSelectEvent}
        />
      </section>
    </Dialog>
  );
}
