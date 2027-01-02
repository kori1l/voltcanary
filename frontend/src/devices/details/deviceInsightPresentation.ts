import { codeLabel } from "../../shared/codeLabel";
import {
  MetricStatus,
  TelemetryOverviewResponse,
} from "../../features/telemetry/model/telemetry.types";
import { isOneOf } from "../../shared/valueMembership";
import { CUSTOM_TIME_RANGE } from "../../shared/filterValues";
import { t } from "../../i18n";
import {
  AnomalyResponse,
  PredictionResponse,
  RecommendationResponse,
  RiskResponse,
} from "../../analytics/analyticsApi";
import { formatMetricValue as formatTelemetryMetricValue } from "../../features/telemetry/model/telemetry.utils";
import { DeviceDetailsTab } from "./DeviceTabs";
import { ChartTimeRange } from "./deviceTelemetryModel";
export function normalizeDeviceTab(value: string | null): DeviceDetailsTab {
  if (
    value === "telemetry" ||
    value === "analytics" ||
    value === "alerts" ||
    value === "maintenance" ||
    value === "configuration" ||
    value === "simulation" ||
    value === "movement"
  ) {
    return value;
  }
  if (value === "registry" || value === "config") {
    return "configuration";
  }
  return "overview";
}

export function buildIncidentSummary(
  overview: TelemetryOverviewResponse,
  riskLevel: string | null,
  range: ChartTimeRange,
) {
  const problemMetric =
    overview.metrics.find((metric) =>
      isOneOf(metric.status, [MetricStatus.CRITICAL, MetricStatus.WARNING, MetricStatus.STALE]),
    ) ??
    overview.metrics.find((metric) => metric.definition.key === "activePowerW") ??
    overview.metrics[0];
  const riskLabel = riskLevel
    ? t("devices.valueRisk", { value0: codeLabel(riskLevel) })
    : t("devices.valueHealth", { value0: codeLabel(overview.health.status) });
  const currentValue = problemMetric
    ? formatTelemetryMetricValue(problemMetric.statistics.latest, problemMetric.definition.unit)
    : t("vehicles.noData");
  const peakValue = problemMetric
    ? formatTelemetryMetricValue(problemMetric.statistics.max, problemMetric.definition.unit)
    : t("vehicles.noData");
  const title = problemMetric
    ? problemMetric.status === MetricStatus.NORMAL
      ? t("devices.valueStable", { value0: problemMetric.definition.name })
      : t("devices.metricWithStatus", {
          metric: problemMetric.definition.name,
          status: codeLabel(problemMetric.status),
        })
    : t("devices.noTelemetryData");
  return {
    riskLabel,
    riskTone: normalizeRiskTone(riskLevel ?? overview.health.status),
    title,
    eventCount: overview.events.length,
    timeRangeLabel:
      range === CUSTOM_TIME_RANGE
        ? t("devices.customRange")
        : t("devices.lastValue", { value0: range }),
    peakValue,
    currentValue,
    conclusion: buildIncidentConclusion(overview, problemMetric?.definition.key),
    problemMetricName: problemMetric?.definition.name ?? t("pages.metric"),
    sampleCount: problemMetric?.statistics.samplesCount ?? 0,
  };
}

export function buildIncidentConclusion(overview: TelemetryOverviewResponse, metricKey?: string) {
  const voltage = overview.metrics.find((metric) => metric.definition.key === "voltageV");
  const current = overview.metrics.find((metric) => metric.definition.key === "currentA");
  if (
    metricKey === "activePowerW" &&
    current?.status !== MetricStatus.NO_DATA &&
    voltage?.status === MetricStatus.NORMAL
  ) {
    return t("devices.powerChangedWithCurrentWhileVoltageStayedStableSo");
  }
  const problem = overview.metrics.find((metric) => metric.definition.key === metricKey);
  return problem?.conclusion ?? overview.health.reason;
}

export function buildWhyBullets(overview: TelemetryOverviewResponse, fallback: string[]) {
  const problem =
    overview.metrics.find((metric) =>
      isOneOf(metric.status, [MetricStatus.CRITICAL, MetricStatus.WARNING, MetricStatus.STALE]),
    ) ??
    overview.metrics.find((metric) => metric.definition.key === "activePowerW") ??
    overview.metrics[0];
  if (!problem) {
    return fallback.slice(0, 4);
  }
  const eventCount = overview.events.filter(
    (event) => !event.metricKey || event.metricKey === problem.definition.key,
  ).length;
  const bullets = [
    eventCount > 0
      ? t("devices.valueCrossedMonitoringRulesValueTimesInTheSelected", {
          value0: problem.definition.name,
          value1: eventCount,
        })
      : t("devices.valueDidNotCrossMonitoringRulesInTheSelected", {
          value0: problem.definition.name,
        }),
    t("devices.peakValueReachedValue", {
      value0: formatTelemetryMetricValue(problem.statistics.max, problem.definition.unit),
    }),
    t("devices.latestValueIsValue", {
      value0: formatTelemetryMetricValue(problem.statistics.latest, problem.definition.unit),
    }),
  ];
  const voltage = overview.metrics.find((metric) => metric.definition.key === "voltageV");
  if (problem.definition.key === "activePowerW" && voltage?.status === MetricStatus.NORMAL) {
    bullets.push(t("devices.voltageStayedStableSoTheIssueIsMoreLikely"));
  }
  return bullets;
}

export function buildAnalyticsSummary(overview: TelemetryOverviewResponse) {
  if (overview.metrics.length === 0) return null;
  const metrics = overview.metrics.map((metric) => ({
    key: metric.definition.key,
    name: metric.definition.name,
    status: metric.status,
    latest: formatTelemetryMetricValue(metric.statistics.latest, metric.definition.unit),
    peak: formatTelemetryMetricValue(metric.statistics.max, metric.definition.unit),
    events: overview.events.filter((event) => event.metricKey === metric.definition.key).length,
  }));
  const warningCount = overview.metrics.filter(
    (metric) => metric.status === MetricStatus.WARNING || metric.status === MetricStatus.STALE,
  ).length;
  const criticalCount = overview.metrics.filter(
    (metric) => metric.status === MetricStatus.CRITICAL,
  ).length;

  const worst =
    overview.metrics.find((metric) => metric.status === MetricStatus.CRITICAL) ??
    overview.metrics.find(
      (metric) => metric.status === MetricStatus.WARNING || metric.status === MetricStatus.STALE,
    ) ??
    overview.metrics[0];
  return {
    metrics,
    warningCount,
    criticalCount,
    eventCount: overview.events.length,
    healthStatus: overview.health.status,
    reasons: [
      t("devices.valueTelemetryEventsWereDetectedInTheSelectedRange", {
        value0: overview.events.length,
      }),
      t("devices.valueMetricsAreOutsideNormalState", { value0: warningCount + criticalCount }),
      t("devices.valueIsTheStrongestSignalLatestValuePeakValue", {
        value0: worst.definition.name,
        value1: formatTelemetryMetricValue(worst.statistics.latest, worst.definition.unit),
        value2: formatTelemetryMetricValue(worst.statistics.max, worst.definition.unit),
      }),
      overview.health.reason,
    ],
  };
}

export function buildPredictionInsight(
  prediction: PredictionResponse | null,
  analytics: NonNullable<ReturnType<typeof buildAnalyticsSummary>>,
) {
  if (
    !prediction ||
    /DISABLED|INSUFFICIENT|UNAVAILABLE|ERROR|FAILED|NO_DATA/i.test(prediction.predictionStatus)
  ) {
    return {
      tone: "neutral",
      title: t("devices.predictionEvidenceUnavailable"),
      summary: prediction
        ? t("devices.predictionStatusValue", { value0: prediction.predictionStatus })
        : t("devices.noPredictionWasReturnedConfigureMlAndCollectSufficient"),
      confidence: t("aiAgent.unavailable"),
      anomalyScore: t("aiAgent.unavailable"),
      degradationScore: t("aiAgent.unavailable"),
      primarySignal: t("aiAgent.unknown"),
      modelVersion: prediction?.modelVersion ?? t("aiAgent.unavailable"),
      evidence: prediction?.explanations ?? [
        t("devices.telemetryObservationsAloneAreNotAModelPrediction"),
      ],
      nextCheck: t("devices.checkMlSettingsDataCoverageAndTheLatestPrediction"),
    };
  }
  const primary =
    analytics.metrics
      .filter((metric) => metric.status !== MetricStatus.NORMAL)
      .sort((left, right) => right.events - left.events)[0] ?? analytics.metrics[0];
  const anomalyScore = prediction.anomalyScore;
  const degradationScore = prediction.degradationScore;
  const confidence = prediction.confidence;
  const tone =
    anomalyScore >= 0.75 || analytics.criticalCount > 0
      ? "critical"
      : anomalyScore >= 0.35 || analytics.warningCount > 0
        ? "warning"
        : "normal";
  const title =
    tone === "critical"
      ? t("devices.highAnomalyRiskPredicted")
      : tone === "warning"
        ? t("devices.anomalyRiskIsElevated")
        : t("devices.noNearTermAnomalyPatternDetected");
  const modelEvidence = prediction?.explanations?.filter(Boolean) ?? [];
  return {
    tone,
    title,
    summary: t("devices.backendPredictionValueHasValueConfidence", {
      value0: codeLabel(prediction.predictionStatus),
      value1: Math.round(confidence * 100),
    }),
    confidence: t("devices.confidencePercent", { percent: Math.round(confidence * 100) }),
    anomalyScore: `${Math.round(anomalyScore * 100)} / 100`,
    degradationScore: `${Math.round(degradationScore * 100)} / 100`,
    primarySignal: primary?.name ?? t("devices.noSignal"),
    modelVersion: prediction?.modelVersion ?? t("devices.telemetryRules"),
    evidence: [
      ...modelEvidence,
      t("devices.valueEventsDetectedInTheSelectedTelemetryWindow", {
        value0: analytics.eventCount,
      }),
      t("devices.valueWarningMetricsAndValueCriticalMetricsAreActive", {
        value0: analytics.warningCount,
        value1: analytics.criticalCount,
      }),
      primary
        ? t("devices.signalLatestAndPeak", {
            name: primary.name,
            latest: primary.latest,
            peak: primary.peak,
          })
        : t("devices.noMetricSamplesAreAvailable"),
    ].slice(0, 5),
    nextCheck:
      tone === "normal"
        ? t("devices.keepMonitoringNoImmediateInterventionIsSuggestedByThe")
        : primary?.key === "activePowerW"
          ? t("devices.checkLoadChangesOperatingModeAndCurrentDrawIf")
          : t("devices.inspectThePrimarySignalAndCompareItWithRelated"),
  };
}

export function normalizeRiskTone(value: string) {
  const normalized = value.toLowerCase();
  if (normalized.includes("critical") || normalized.includes("high")) return "critical";
  if (normalized.includes("medium") || normalized.includes("warning")) return "high";
  if (normalized.includes("low") || normalized.includes("normal")) return "low";
  return "neutral";
}

export function getRiskInsight(
  risk: RiskResponse | null,
  anomalies: AnomalyResponse[],
  recommendations: RecommendationResponse[],
) {
  if (!risk) {
    return {
      tone: "neutral",
      title: t("devices.noRiskScoreAvailable"),
      description: t("devices.telemetryExistsButAnalyticsHaveNotProducedACurrentRisk"),
      reasons: [t("devices.riskHasNotBeenCalculatedForTheCurrentWindow")],
      nextAction: t("devices.recalculateRiskAfterNewTelemetryArrives"),
    };
  }

  const level = codeLabel(risk.level);
  const topAnomaly = anomalies[0];
  const topRecommendation = recommendations[0];
  const reasons =
    risk.explanations.length > 0
      ? risk.explanations.map(formatInsightText)
      : anomalies.length > 0
        ? anomalies.slice(0, 3).map((anomaly) => formatInsightText(anomaly.type))
        : [t("devices.noCurrentAnomalyExplanationWasReturnedByAnalytics")];
  const title = topAnomaly
    ? `${t("devices.valueRisk", { value0: level })} - ${formatInsightText(topAnomaly.type)}`
    : t("devices.valueRiskDetected", { value0: level });
  const description = topAnomaly
    ? t("devices.valueIfThisRepeatsCheckTheDeviceLoadPower", { value0: topAnomaly.description })
    : t("devices.riskScoreIsValueOutOf100ReviewRecent", { value0: Math.round(risk.score) });

  return {
    tone: risk.level.toLowerCase(),
    title,
    description,
    reasons,
    nextAction: topRecommendation
      ? topRecommendation.description
      : t("devices.checkPowerLoadAndOperatingConditionsThenMarkThis"),
  };
}

export function formatInsightText(value: string) {
  return codeLabel(value).replace("P90", t("devices.typicalRange2")).replace("Ml", "ML");
}
