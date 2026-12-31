import { ALL_FILTER, CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import {
  DatasetWorkbenchPreviewStatus,
  type DatasetWorkbenchDraft,
  type DatasetWorkbenchQuickRange,
  type DatasetWorkbenchValidation,
} from "./datasetWorkbench.types";
import { MlTrainingSplitStrategy } from "../../../analytics/mlDatasetContract";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import {
  MlMetricSelectionMode,
  MlWorkbenchGateStatus,
  type MlDatasetWorkbenchPreviewRequest,
  type MlDatasetWorkbenchPreviewResponse,
  MlWorkbenchStatus,
} from "../../../analytics/mlDatasetPreviewContract";
import { DeviceStatus, type Device } from "../../../devices/devicesApi";
import { t } from "../../../i18n";

const hourMs = 60 * 60 * 1000;

const dayMs = 24 * hourMs;

export const maxPreviewRangeDays = 30;
export const DEFAULT_HORIZON_DAYS = 30;

export const defaultDatasetWorkbenchDraft: DatasetWorkbenchDraft = {
  get name() {
    return t("features.internalTelemetryTrainingSet");
  },
  description: "",
  modelFamily: MlModelFamily.ANOMALY_DETECTION,
  horizonDays: DEFAULT_HORIZON_DAYS,
  deviceIds: [],
  deviceQuery: "",
  deviceTypeFilter: ALL_FILTER,
  deviceStatusFilter: ALL_FILTER,
  metricSelectionMode: MlMetricSelectionMode.COMMON,
  selectedMetrics: [],
  focusedMetric: "",
  from: "2026-07-01T00:00",
  to: "2026-07-02T00:00",
  quickRange: CUSTOM_TIME_RANGE,
  selectedCandidateId: null,
  splitStrategy: MlTrainingSplitStrategy.TIME_BASED,
  featureConfigVersion: "feature-config-v1",
  minSamplesPerMetric: 24,
  maxSamplingGapSeconds: 21600,
};

export function datasetWorkbenchDraftKey(accountId: string) {
  return `voltcanary.ml.${accountId}.datasets.ANOMALY_DETECTION.internal-dataset`;
}

export function applyQuickRange(
  range: DatasetWorkbenchQuickRange,
  now = new Date(),
): Pick<DatasetWorkbenchDraft, "from" | "to" | "quickRange"> {
  if (range === CUSTOM_TIME_RANGE) {
    return {
      from: defaultDatasetWorkbenchDraft.from,
      to: defaultDatasetWorkbenchDraft.to,
      quickRange: range,
    };
  }
  const duration = range === "24h" ? dayMs : range === "7d" ? 7 * dayMs : 30 * dayMs;
  return {
    from: isoToDateTimeLocal(new Date(now.getTime() - duration).toISOString()),
    to: isoToDateTimeLocal(now.toISOString()),
    quickRange: range,
  };
}

export function buildPreviewRequest(
  draft: DatasetWorkbenchDraft,
): MlDatasetWorkbenchPreviewRequest {
  return {
    modelFamily: draft.modelFamily,
    deviceIds: draft.deviceIds,
    deviceType: draft.deviceTypeFilter === ALL_FILTER ? null : draft.deviceTypeFilter,
    deviceMetadata: {},
    metricSelectionMode: draft.metricSelectionMode,
    selectedMetrics: draft.selectedMetrics,
    from: dateTimeLocalToIso(draft.from),
    to: dateTimeLocalToIso(draft.to),
    quickRange: draft.quickRange,
    horizonDays: draft.modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.horizonDays : null,
    splitStrategy: draft.splitStrategy,
    splitConfigJson: "{}",
    featureConfigVersion: draft.featureConfigVersion.trim() || "feature-config-v1",
    minSamplesPerMetric: draft.minSamplesPerMetric,
    maxSamplingGapSeconds: draft.maxSamplingGapSeconds,
    candidateLimit: 4,
  };
}

export function reconcileDraftWithPreview(
  draft: DatasetWorkbenchDraft,
  preview: MlDatasetWorkbenchPreviewResponse,
): DatasetWorkbenchDraft {
  const availableNames = availableMetricNames(preview);
  const defaultMetrics = preview.createRequestDefaults.metrics.filter((metric) =>
    availableNames.includes(metric),
  );
  const selectedMetrics = draft.selectedMetrics.length > 0 ? draft.selectedMetrics : defaultMetrics;
  const focusedMetric =
    selectedMetrics.includes(draft.focusedMetric) && availableNames.includes(draft.focusedMetric)
      ? draft.focusedMetric
      : (selectedMetrics.find((metric) => availableNames.includes(metric)) ??
        availableNames[0] ??
        "");

  return {
    ...draft,
    selectedMetrics,
    focusedMetric,
    selectedCandidateId: preview.recommendedCandidateId ?? draft.selectedCandidateId,
    splitStrategy: preview.createRequestDefaults.splitStrategy ?? draft.splitStrategy,
    featureConfigVersion:
      preview.createRequestDefaults.featureConfigVersion ?? draft.featureConfigVersion,
    minSamplesPerMetric:
      preview.createRequestDefaults.minSamplesPerMetric ?? draft.minSamplesPerMetric,
    maxSamplingGapSeconds:
      preview.createRequestDefaults.maxSamplingGapSeconds ?? draft.maxSamplingGapSeconds,
  };
}

export function selectedDeviceSummary(
  devices: Device[],
  deviceIds: string[],
  preview: MlDatasetWorkbenchPreviewResponse | null,
) {
  const selectedDevices = devices.filter((device) => deviceIds.includes(device.id));
  const staleDeviceIds = deviceIds.filter(
    (id) => devices.length > 0 && !devices.some((device) => device.id === id),
  );
  const activeCount = selectedDevices.filter((device) =>
    isActiveDeviceStatus(device.status),
  ).length;
  const telemetryPresentCount = selectedDevices.filter((device) =>
    deviceHasTelemetryMetadata(device, preview),
  ).length;

  return {
    selectedCount: deviceIds.length,
    knownCount: selectedDevices.length,
    activeCount,
    inactiveCount: selectedDevices.length - activeCount,
    telemetryPresentCount,
    missingTelemetryCount: selectedDevices.length - telemetryPresentCount,
    staleDeviceIds,
  };
}

export function filterDevices(devices: Device[], draft: DatasetWorkbenchDraft) {
  const query = draft.deviceQuery.trim().toLowerCase();
  return devices.filter((device) => {
    if (draft.deviceTypeFilter !== ALL_FILTER && device.type !== draft.deviceTypeFilter) {
      return false;
    }
    if (draft.deviceStatusFilter !== ALL_FILTER && device.status !== draft.deviceStatusFilter) {
      return false;
    }
    if (!query) {
      return true;
    }
    return [
      device.id,
      device.name,
      device.type,
      device.status,
      device.locationId ?? "",
      device.manufacturer ?? "",
      device.model ?? "",
    ].some((value) => value.toLowerCase().includes(query));
  });
}

export function availableMetricNames(preview: MlDatasetWorkbenchPreviewResponse | null) {
  return preview?.availableMetrics.map((metric) => metric.metricName) ?? [];
}

export function metricByName(
  preview: MlDatasetWorkbenchPreviewResponse | null,
  metricName: string,
) {
  return preview?.availableMetrics.find((metric) => metric.metricName === metricName) ?? null;
}

export function validateWorkbench(
  draft: DatasetWorkbenchDraft,
  devices: Device[],
  preview: MlDatasetWorkbenchPreviewResponse | null,
  previewStatus: DatasetWorkbenchPreviewStatus,
): DatasetWorkbenchValidation {
  const staleDeviceIds = selectedDeviceSummary(devices, draft.deviceIds, preview).staleDeviceIds;
  const availableNames = availableMetricNames(preview);
  const staleMetrics = preview
    ? draft.selectedMetrics.filter((metric) => !availableNames.includes(metric))
    : [];
  const blockingReasons = [
    ...staleDeviceIds.map((id) =>
      t("features.deviceValueIsNoLongerAvailableInTheSelector", { value0: id }),
    ),
    ...staleMetrics.map((metric) =>
      t("features.metricValueIsNotAvailableInTheLatestPreview", { value0: metric }),
    ),
    ...(preview?.blockingReasons ?? []),
    ...(preview?.qualityGates ?? [])
      .filter((gate) => gate.status === MlWorkbenchGateStatus.BLOCK && gate.blocking)
      .map((gate) => gate.message),
  ].filter(Boolean);
  const warningReasons = [
    ...(preview?.warningReasons ?? []),
    ...(preview?.qualityGates ?? [])
      .filter((gate) => gate.status === MlWorkbenchGateStatus.WARN)
      .map((gate) => gate.message),
  ].filter(Boolean);

  let createDisabledReason: string | null = null;
  if (!draft.name.trim()) {
    createDisabledReason = t("features.datasetNameIsRequired");
  } else if (draft.deviceIds.length === 0) {
    createDisabledReason = t("features.selectAtLeastOneDevice");
  } else if (draft.selectedMetrics.length === 0) {
    createDisabledReason = t("features.selectAtLeastOnePreviewMetric");
  } else if (!isValidRange(draft.from, draft.to)) {
    createDisabledReason = t("features.fromMustBeBeforeTo");
  } else if (!isSupportedPreviewRange(draft.from, draft.to)) {
    createDisabledReason = t("features.previewRangeMustBeValueDaysOrLess", {
      value0: maxPreviewRangeDays,
    });
  } else if (previewStatus === DatasetWorkbenchPreviewStatus.IDLE) {
    createDisabledReason = t("features.runPreviewBeforeCreatingADataset");
  } else if (previewStatus === DatasetWorkbenchPreviewStatus.LOADING) {
    createDisabledReason = t("features.previewIsStillLoading");
  } else if (previewStatus === DatasetWorkbenchPreviewStatus.STALE) {
    createDisabledReason = t("features.previewIsStaleRefreshPreviewFirst");
  } else if (previewStatus === DatasetWorkbenchPreviewStatus.ERROR) {
    createDisabledReason = t("features.previewFailedRetryBeforeCreating");
  } else if (preview?.status === MlWorkbenchStatus.BLOCKED) {
    createDisabledReason = t("features.previewIsBlocked");
  } else if (blockingReasons.length > 0) {
    createDisabledReason = blockingReasons[0];
  }

  return {
    staleDeviceIds,
    staleMetrics,
    blockingReasons,
    warningReasons,
    createDisabled: Boolean(createDisabledReason),
    createDisabledReason,
  };
}

export function dateTimeLocalToIso(value: string) {
  const date = new Date(value);
  return Number.isFinite(date.getTime()) ? date.toISOString() : value;
}

export function isoToDateTimeLocal(value: string) {
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) {
    return value.slice(0, 16);
  }
  const pad = (item: number) => String(item).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function isValidRange(from: string, to: string) {
  const fromMs = new Date(from).getTime();
  const toMs = new Date(to).getTime();
  return Number.isFinite(fromMs) && Number.isFinite(toMs) && fromMs < toMs;
}

export function previewRangeDays(from: string, to: string) {
  const fromMs = new Date(from).getTime();
  const toMs = new Date(to).getTime();
  if (!Number.isFinite(fromMs) || !Number.isFinite(toMs) || toMs <= fromMs) {
    return null;
  }
  return (toMs - fromMs) / dayMs;
}

export function isSupportedPreviewRange(from: string, to: string) {
  const days = previewRangeDays(from, to);
  return days !== null && days <= maxPreviewRangeDays;
}

function isActiveDeviceStatus(status: DeviceStatus) {
  return status === DeviceStatus.ACTIVE;
}

function deviceHasTelemetryMetadata(
  device: Device,
  preview: MlDatasetWorkbenchPreviewResponse | null,
) {
  if (preview?.availableMetrics.some((metric) => metric.devicesWithMetric > 0)) {
    return true;
  }
  const metadata = device.metadata ?? {};
  return ["metrics", "mlMetrics", "telemetryMetrics"].some((key) => {
    const raw = metadata[key];
    if (Array.isArray(raw)) {
      return raw.length > 0;
    }
    if (typeof raw === "string") {
      return raw.split(/[\n,]+/).some((item) => item.trim());
    }
    return false;
  });
}

/** A stored draft with defaults for the fields that it does not have. */
export function restoreWorkbenchDraft(
  stored: Partial<DatasetWorkbenchDraft> | null,
): DatasetWorkbenchDraft {
  return {
    ...defaultDatasetWorkbenchDraft,
    ...(stored ?? {}),
    modelFamily:
      stored?.modelFamily === MlModelFamily.FAILURE_PREDICTION
        ? MlModelFamily.FAILURE_PREDICTION
        : MlModelFamily.ANOMALY_DETECTION,
    metricSelectionMode:
      stored?.metricSelectionMode === MlMetricSelectionMode.ALL_AVAILABLE
        ? MlMetricSelectionMode.ALL_AVAILABLE
        : MlMetricSelectionMode.COMMON,
    selectedCandidateId: stored?.selectedCandidateId ?? null,
  };
}

export function canAutoPreview(draft: DatasetWorkbenchDraft) {
  if (
    draft.deviceIds.length === 0 ||
    !isValidRange(draft.from, draft.to) ||
    !isSupportedPreviewRange(draft.from, draft.to)
  ) {
    return false;
  }
  return (
    draft.modelFamily !== MlModelFamily.FAILURE_PREDICTION ||
    Boolean(draft.horizonDays && draft.horizonDays > 0)
  );
}
