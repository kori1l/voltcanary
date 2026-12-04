import { MlModelFamily } from "../../../analytics/mlModuleApi";
import { MlMetricSelectionMode } from "../../../analytics/mlModuleApi";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { type FormEvent, useEffect, useMemo, useRef, useState } from "react";
import {
  createInternalTelemetryDataset,
  previewInternalTelemetryDataset,
} from "../../../analytics/mlModuleApi";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { useEntityCommands } from "../../../components/useEntityCommands";
import type { MlDatasetSummary, MlInternalDatasetResponse } from "../../../analytics/mlModuleApi";
import type { Device } from "../../../devices/devicesApi";
import { CandidateWindowList } from "./CandidateWindowList";
import { DatasetReadinessPanel } from "./DatasetReadinessPanel";
import { DeviceScopeSelector } from "./DeviceScopeSelector";
import { MetricCoverageMatrix } from "./MetricCoverageMatrix";
import { TelemetryWindowChart } from "./TelemetryWindowChart";
import { decodeDraftFields, draftScope, scopedDraftKey } from "../../../components/scopedDrafts";
import { useScopedDraftValue } from "../../../components/useScopedDraftValue";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../../components/workflowDraftContext";
import type {
  DatasetWorkbenchDefaults,
  DatasetWorkbenchDraft,
  DatasetWorkbenchPreviewState,
  DatasetWorkbenchQuickRange,
} from "../model/datasetWorkbench.types";
import {
  applyQuickRange,
  buildPreviewRequest,
  datasetWorkbenchDraftKey,
  dateTimeLocalToIso,
  defaultDatasetWorkbenchDraft,
  humanizeModelFamily,
  isSupportedPreviewRange,
  isValidRange,
  maxPreviewRangeDays,
  reconcileDraftWithPreview,
  validateWorkbench,
} from "../model/datasetWorkbench.utils";

export function DatasetWorkbench({
  accountId,
  existingDatasets = [],
  refreshRecords,
  devices: suppliedDevices,
  workflowMode,
  onCreate,
  onCreatedFromWorkbench,
  onWorkflowModeChange,
}: {
  accountId: string;
  existingDatasets?: MlDatasetSummary[];
  refreshRecords?: () => Promise<unknown>;
  devices: Device[];
  workflowMode: DatasetWorkbenchDraft["modelFamily"];
  onCreate: (
    body: Parameters<typeof createInternalTelemetryDataset>[0],
  ) => Promise<MlInternalDatasetResponse>;
  onCreatedFromWorkbench: (defaults: DatasetWorkbenchDefaults) => void;
  onWorkflowModeChange: (mode: DatasetWorkbenchDraft["modelFamily"]) => void;
}) {
  const { t } = useTranslation();
  const [discoveredDevices, setDiscoveredDevices] = useState<Device[]>([]);
  const devices = useMemo(
    () => [
      ...new Map(
        [...suppliedDevices, ...discoveredDevices].map((device) => [device.id, device]),
      ).values(),
    ],
    [suppliedDevices, discoveredDevices],
  );
  const commands = useEntityCommands();
  const submitted = useRef<{ name: string; ids: Set<string> } | null>(null);
  const scope = draftScope(accountId, "dataset-workbench", "new-dataset-v1");
  const draftKey = scope ? scopedDraftKey(scope) : "volatile";
  const [draft, setDraft, clearPersistedDraft, restoredDraft] = useScopedDraftValue(
    scope,
    defaultDatasetWorkbenchDraft,
    (value) => {
      const fields = decodeDraftFields(value, defaultDatasetWorkbenchDraft);
      return fields ? mergeDraft(fields) : null;
    },
    datasetWorkbenchDraftKey(accountId),
  );
  useWorkflowDraft(restoredDraft, clearPersistedDraft);
  const [previewState, setPreviewState] = useState<DatasetWorkbenchPreviewState>({
    preview: null,
    status: "idle",
    error: null,
  });
  const [localError, setLocalError] = useState<string | null>(null);
  const [createSummary, setCreateSummary] = useState<string | null>(null);
  const previewVersion = useRef(0);

  useEffect(() => {
    setPreviewState({ preview: null, status: "idle", error: null });
    setCreateSummary(null);
  }, [draftKey]);

  useEffect(() => {
    setDraft((current) =>
      current.modelFamily === workflowMode
        ? current
        : {
            ...current,
            modelFamily: workflowMode,
            horizonDays:
              workflowMode === MlModelFamily.FAILURE_PREDICTION ? current.horizonDays : 30,
          },
    );
    setPreviewState((current) =>
      current.status === "ready" || current.status === "loading"
        ? { ...current, status: "stale", error: null }
        : current,
    );
  }, [workflowMode]);

  useEffect(() => {
    if (!canAutoPreview(draft)) {
      return;
    }
    const handle = window.setTimeout(() => {
      void runPreview();
    }, 450);
    return () => window.clearTimeout(handle);
  }, [
    draft.deviceIds.join("|"),
    draft.from,
    draft.to,
    draft.modelFamily,
    draft.horizonDays,
    draft.metricSelectionMode,
    draft.selectedMetrics.join("|"),
    draft.splitStrategy,
    draft.featureConfigVersion,
    draft.minSamplesPerMetric,
    draft.maxSamplingGapSeconds,
  ]);

  const validation = useMemo(
    () => validateWorkbench(draft, devices, previewState.preview, previewState.status),
    [devices, draft, previewState.preview, previewState.status],
  );

  function patchDraft(patch: Partial<DatasetWorkbenchDraft>, affectsPreview = true) {
    setDraft((current) => ({ ...current, ...patch }));
    setCreateSummary(null);
    setLocalError(null);
    if (!affectsPreview) {
      return;
    }
    previewVersion.current += 1;
    setPreviewState((current) =>
      current.status === "ready" || current.status === "loading"
        ? { ...current, status: "stale", error: null }
        : current,
    );
  }

  function selectQuickRange(quickRange: DatasetWorkbenchQuickRange) {
    if (quickRange === "custom") {
      patchDraft({ quickRange });
      return;
    }
    patchDraft(applyQuickRange(quickRange));
  }

  async function runPreview() {
    if (draft.deviceIds.length === 0) {
      setLocalError(t("features.selectAtLeastOneDeviceBeforePreview"));
      return;
    }
    if (!isValidRange(draft.from, draft.to)) {
      setLocalError(t("features.fromMustBeBeforeTo"));
      return;
    }
    if (!isSupportedPreviewRange(draft.from, draft.to)) {
      setLocalError(
        t("features.previewRangeMustBeValueDaysOrLessNarrow", { value0: maxPreviewRangeDays }),
      );
      return;
    }
    if (
      draft.modelFamily === MlModelFamily.FAILURE_PREDICTION &&
      (!draft.horizonDays || draft.horizonDays < 1)
    ) {
      setLocalError(t("features.failurePredictionRequiresAPositiveHorizon"));
      return;
    }
    const version = previewVersion.current + 1;
    previewVersion.current = version;
    setLocalError(null);
    setCreateSummary(null);
    setPreviewState((current) => ({ preview: current.preview, status: "loading", error: null }));
    try {
      const response = await previewInternalTelemetryDataset(buildPreviewRequest(draft));
      if (previewVersion.current !== version) {
        return;
      }
      setPreviewState({ preview: response, status: "ready", error: null });
      setDraft((current) => reconcileDraftWithPreview(current, response));
    } catch (error) {
      if (previewVersion.current !== version) {
        return;
      }
      setPreviewState({ preview: null, status: "error", error: readableError(error) });
    }
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (commands.isBlocked("dataset:create")) return;
    const currentValidation = validateWorkbench(
      draft,
      devices,
      previewState.preview,
      previewState.status,
    );
    if (currentValidation.createDisabled) {
      setLocalError(currentValidation.createDisabledReason);
      return;
    }
    if (!previewState.preview) {
      setLocalError(t("features.runPreviewBeforeCreatingADataset"));
      return;
    }
    const preview = previewState.preview;
    submitted.current = {
      name: draft.name.trim(),
      ids: new Set(existingDatasets.map((dataset) => dataset.datasetVersionId)),
    };
    try {
      await commands.run("dataset:create", {
        label: t("features.createDataset"),
        nonIdempotent: true,
        mutate: () =>
          onCreate({
            name: draft.name.trim(),
            description: draft.description.trim() || null,
            deviceIds: draft.deviceIds,
            deviceType: draft.deviceTypeFilter === "all" ? null : draft.deviceTypeFilter,
            deviceMetadata: {},
            metrics: draft.selectedMetrics,
            from: dateTimeLocalToIso(draft.from),
            to: dateTimeLocalToIso(draft.to),
            splitStrategy: draft.splitStrategy,
            splitConfigJson: "{}",
            featureConfigVersion: draft.featureConfigVersion.trim() || "feature-config-v1",
            minSamplesPerMetric: draft.minSamplesPerMetric,
            maxSamplingGapSeconds: draft.maxSamplingGapSeconds,
            previewId: preview.previewId,
            previewHash: preview.previewHash,
            modelFamily: draft.modelFamily,
            horizonDays:
              draft.modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.horizonDays : null,
            metricSelectionMode: draft.metricSelectionMode,
          }),
        onCommitted: (response) => {
          onCreatedFromWorkbench({
            modelFamily: draft.modelFamily,
            horizonDays:
              draft.modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.horizonDays : null,
            datasetName: draft.name.trim(),
          });
          clearDraft();
          setCreateSummary(
            t("features.createdDatasetValueValueAcceptedValueRejectedValueWarnings", {
              value0: response.status,
              value1: response.acceptedRows,
              value2: response.rejectedRows,
              value3: response.warningCount,
            }),
          );
        },
        refresh: refreshRecords,
      });
    } catch (error) {
      setLocalError(readableError(error));
    }
  }

  function clearDraft() {
    clearPersistedDraft();
    markWorkflowDraftSaved("dataset-workbench");
    setPreviewState({ preview: null, status: "idle", error: null });
  }

  return (
    <form className="panel dataset-workbench" data-draft-id="dataset-workbench" onSubmit={submit}>
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["dataset:create"]?.phase === "unknown-result" ? (
        <div>
          <p>
            {t("features.reviewDatasetVersionsBeforeCreatingAnotherDatasetMatchingNamesRequire")}
          </p>
          {existingDatasets
            .filter(
              (dataset) =>
                submitted.current &&
                dataset.name === submitted.current.name &&
                !submitted.current.ids.has(dataset.datasetVersionId),
            )
            .map((dataset) => (
              <button
                type="button"
                key={dataset.datasetVersionId}
                onClick={() => {
                  commands.reconcile("dataset:create", { id: dataset.datasetVersionId });
                  clearDraft();
                }}
              >
                <Trans
                  i18nKey="features.useMatchingDataset2"
                  values={{ value0: dataset.name, value1: dataset.datasetVersionId }}
                />
              </button>
            ))}
        </div>
      ) : null}
      <div className="section-header">
        <div>
          <h2>{t("features.datasetWorkbench")}</h2>
          <p>
            {t(
              "features.previewTelemetryCoverageCandidateWindowsAndReadinessBeforeCommittingImmutable",
            )}
          </p>
        </div>
        <span
          className={`workbench-preview-state workbench-preview-${previewState.status}`}
          aria-live="polite"
        >
          {previewState.status === "ready" && previewState.preview
            ? previewState.preview.status
            : previewState.status}
        </span>
      </div>
      {localError && <div className="error-message">{localError}</div>}
      {previewState.error && <div className="error-message">{previewState.error}</div>}
      {restoredDraft && (
        <div className="warning-message">{t("features.restoredUnsavedDatasetDraft")}</div>
      )}
      {createSummary && <div className="success-message">{createSummary}</div>}

      <section
        className="workbench-section workbench-header-controls"
        aria-label={t("features.workbenchControls")}
      >
        <div className="workbench-control-grid workbench-control-grid-wide">
          <label>
            {t("features.datasetName")}{" "}
            <input
              value={draft.name}
              onChange={(event) => patchDraft({ name: event.target.value }, false)}
              required
            />
          </label>
          <label>
            {t("features.description")}{" "}
            <input
              value={draft.description}
              onChange={(event) => patchDraft({ description: event.target.value }, false)}
            />
          </label>
          <label>
            {t("design.modelFamily")}{" "}
            <select
              value={draft.modelFamily}
              onChange={(event) => {
                const modelFamily = event.target.value as DatasetWorkbenchDraft["modelFamily"];
                patchDraft({
                  modelFamily,
                  horizonDays:
                    modelFamily === MlModelFamily.FAILURE_PREDICTION ? draft.horizonDays : 30,
                });
                onWorkflowModeChange(modelFamily);
              }}
            >
              <option value="ANOMALY_DETECTION">{t("features.anomalyDetection")}</option>
              <option value="FAILURE_PREDICTION">{t("design.failurePrediction")}</option>
            </select>
          </label>
          {draft.modelFamily === MlModelFamily.FAILURE_PREDICTION && (
            <label>
              {t("features.failureHorizon")}{" "}
              <input
                min="1"
                max="365"
                type="number"
                value={draft.horizonDays}
                onChange={(event) => patchDraft({ horizonDays: Number(event.target.value) })}
              />
            </label>
          )}
          <label>
            {t("features.quickRange")}{" "}
            <select
              value={draft.quickRange}
              onChange={(event) =>
                selectQuickRange(event.target.value as DatasetWorkbenchQuickRange)
              }
            >
              <option value="24h">{t("features.last24Hours")}</option>
              <option value="7d">{t("features.last7Days")}</option>
              <option value="30d">{t("features.last30Days")}</option>
              <option value="custom">{t("devices.custom")}</option>
            </select>
          </label>
        </div>
        <div className="workbench-current-intent">
          <strong>{humanizeModelFamily(draft.modelFamily)}</strong>
          <span>
            <Trans
              i18nKey="features.devicesMetrics"
              values={{
                value0: draft.deviceIds.length,
                value1: draft.selectedMetrics.length,
                value2: draft.splitStrategy,
              }}
            />
          </span>
        </div>
      </section>

      <div className="workbench-scope-grid">
        <div className="workbench-scope-devices">
          <DeviceScopeSelector
            onDeviceAdded={(device) => {
              setDiscoveredDevices((current) => [
                ...current.filter((item) => item.id !== device.id),
                device,
              ]);
              patchDraft({ deviceIds: [...new Set([...draft.deviceIds, device.id])] });
            }}
            devices={devices}
            draft={draft}
            preview={previewState.preview}
            onPatch={patchDraft}
          />
        </div>
        <div className="workbench-scope-metrics">
          <MetricCoverageMatrix
            draft={draft}
            preview={previewState.preview}
            previewStatus={previewState.status}
            staleMetrics={validation.staleMetrics}
            onPatch={patchDraft}
          />
        </div>
      </div>

      <TelemetryWindowChart
        draft={draft}
        preview={previewState.preview}
        previewStatus={previewState.status}
        onPatch={patchDraft}
      />

      <div className="workbench-review-grid">
        <CandidateWindowList draft={draft} preview={previewState.preview} onPatch={patchDraft} />
        <DatasetReadinessPanel
          draft={draft}
          preview={previewState.preview}
          previewStatus={previewState.status}
          validation={validation}
        />
      </div>

      <section className="workbench-section" aria-label={t("features.datasetCommitControls")}>
        <div className="workbench-control-grid">
          <label>
            {t("features.split")}{" "}
            <select
              value={draft.splitStrategy}
              onChange={(event) =>
                patchDraft({
                  splitStrategy: event.target.value as DatasetWorkbenchDraft["splitStrategy"],
                })
              }
            >
              <option value="TIME_BASED">{t("features.timeBased")}</option>
              <option value="DEVICE_BASED">{t("features.deviceBased")}</option>
              <option value="RANDOM">{t("features.random")}</option>
            </select>
          </label>
          <label>
            {t("features.featureConfig")}{" "}
            <input
              value={draft.featureConfigVersion}
              onChange={(event) => patchDraft({ featureConfigVersion: event.target.value })}
            />
          </label>
          <label>
            {t("features.minSamples")}{" "}
            <input
              min="1"
              type="number"
              value={draft.minSamplesPerMetric}
              onChange={(event) => patchDraft({ minSamplesPerMetric: Number(event.target.value) })}
            />
          </label>
          <label>
            {t("features.maxGapSeconds")}{" "}
            <input
              min="1"
              type="number"
              value={draft.maxSamplingGapSeconds}
              onChange={(event) =>
                patchDraft({ maxSamplingGapSeconds: Number(event.target.value) })
              }
            />
          </label>
        </div>
        {validation.createDisabledReason && (
          <div className="warning-message">{validation.createDisabledReason}</div>
        )}
        <div className="action-row action-row-start">
          <button
            className="ghost-button"
            disabled={previewState.status === "loading"}
            onClick={() => void runPreview()}
            type="button"
          >
            {previewState.status === "loading"
              ? t("features.previewing")
              : previewState.status === "stale"
                ? t("features.refreshPreview")
                : t("features.previewDataset")}
          </button>
          <button
            className="primary-button"
            disabled={validation.createDisabled || commands.isBlocked("dataset:create")}
            title={validation.createDisabledReason ?? undefined}
          >
            {t("features.createDatasetVersion")}
          </button>
          <button className="ghost-button" onClick={clearDraft} type="button">
            {t("features.resetDraft")}
          </button>
        </div>
      </section>
    </form>
  );
}

function mergeDraft(stored: Partial<DatasetWorkbenchDraft> | null): DatasetWorkbenchDraft {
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

function readableError(error: unknown) {
  if (error instanceof Error && error.message.trim()) {
    if (/service unavailable|503|temporarily unavailable/i.test(error.message)) {
      return t("features.datasetPreviewIsTemporarilyUnavailableIfTheSelectedRange", {
        value0: maxPreviewRangeDays,
      });
    }
    return error.message;
  }
  return t("features.datasetPreviewIsUnavailableTryAgainAfterDependenciesRecover");
}

function canAutoPreview(draft: DatasetWorkbenchDraft) {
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
