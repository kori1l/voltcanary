import { codeLabel } from "../../../shared/codeLabel";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import {
  MlWorkbenchGateStatus,
  type MlDatasetMetricCoverage,
  MlWorkbenchStatus,
} from "../../../analytics/mlDatasetPreviewContract";
import i18n, { activeLanguage, t } from "../../../i18n";
import type { DatasetWorkbenchModelFamily } from "./datasetWorkbench.types";

const SECONDS_PER_HOUR = 3600;
const SECONDS_PER_DAY = 24 * SECONDS_PER_HOUR;

export function formatPercent(value: number | null | undefined) {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "N/A";
  }
  return `${Math.round(value * 100)}%`;
}

export function formatNumber(value: number | null | undefined) {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "N/A";
  }
  return Number.isInteger(value)
    ? value.toLocaleString(i18n.resolvedLanguage)
    : value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 2 });
}

export function formatSeconds(value: number | null | undefined) {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "N/A";
  }
  if (value >= SECONDS_PER_DAY) {
    return `${formatNumber(value / SECONDS_PER_DAY)}d`;
  }
  if (value >= SECONDS_PER_HOUR) {
    return `${formatNumber(value / SECONDS_PER_HOUR)}h`;
  }
  return `${formatNumber(value)}s`;
}

export function formatDateTime(value: string) {
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) {
    return value;
  }
  return date.toLocaleString(activeLanguage(), {
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export function statusLabel(value: string) {
  return codeLabel(value);
}

export function workbenchStatusClass(status: string) {
  if (status === MlWorkbenchStatus.READY || status === MlWorkbenchGateStatus.PASS) {
    return "workbench-status-ready";
  }
  if (
    status === MlWorkbenchStatus.READY_WITH_WARNINGS ||
    status === MlWorkbenchGateStatus.WARN ||
    status === MlWorkbenchStatus.NO_DATA
  ) {
    return "workbench-status-warning";
  }
  if (status === MlWorkbenchStatus.BLOCKED || status === MlWorkbenchGateStatus.BLOCK) {
    return "workbench-status-blocked";
  }
  return "workbench-status-muted";
}

export function metricStatusReason(metric: MlDatasetMetricCoverage) {
  if (metric.blockingReasons.length > 0) {
    return metric.blockingReasons.join(" ");
  }
  if (metric.warningReasons.length > 0) {
    return metric.warningReasons.join(" ");
  }
  return statusLabel(metric.status);
}

export function humanizeModelFamily(value: DatasetWorkbenchModelFamily) {
  return value === MlModelFamily.FAILURE_PREDICTION
    ? t("design.failurePrediction")
    : t("features.anomalyDetection");
}

export function humanizeFeatureName(value: string) {
  return value
    .replace(/[_-]+/g, " ")
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .split(/\s+/)
    .filter(Boolean)
    .map((part) =>
      part.length <= 2 ? part.toUpperCase() : part.replace(/^./, (match) => match.toUpperCase()),
    )
    .join(" ");
}
