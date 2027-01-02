import { codeLabel } from "../../../shared/codeLabel";
import { ALL_FILTER } from "../../../shared/filterValues";
import {
  DatasetWorkbenchPreviewStatus,
  type DatasetWorkbenchDefaults,
  type DatasetWorkbenchDraft,
  type DatasetWorkbenchPreviewState,
} from "../model/datasetWorkbench.types";
import { CommandPhase, useEntityCommands } from "../../../components/useEntityCommands";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import {
  createInternalTelemetryDataset,
  previewInternalTelemetryDataset,
} from "../../../analytics/mlDatasetsApi";
import type {
  MlDatasetSummary,
  MlInternalDatasetResponse,
} from "../../../analytics/mlDatasetContract";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { type FormEvent, useEffect, useMemo, useRef, useState, useEffectEvent } from "react";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { ApiError } from "../../../api/client";
import { HttpStatus } from "../../../api/httpStatus";
import type { Device } from "../../../devices/devicesApi";
import { CandidateWindowList } from "./CandidateWindowList";
import { DatasetReadinessPanel } from "./DatasetReadinessPanel";
import { DatasetQualityControls, DatasetScopeControls } from "./DatasetDraftControls";
import { DeviceScopeSelector } from "./DeviceScopeSelector";
import { MetricCoverageMatrix } from "./MetricCoverageMatrix";
import { TelemetryWindowChart } from "./TelemetryWindowChart";
import { decodeDraftFields, draftScope, scopedDraftKey } from "../../../components/scopedDrafts";
import { useScopedDraftValue } from "../../../components/useScopedDraftValue";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../../components/workflowDraftContext";
import {
  canAutoPreview,
  buildPreviewRequest,
  datasetWorkbenchDraftKey,
  DEFAULT_HORIZON_DAYS,
  dateTimeLocalToIso,
  defaultDatasetWorkbenchDraft,
  isSupportedPreviewRange,
  isValidRange,
  maxPreviewRangeDays,
  reconcileDraftWithPreview,
  restoreWorkbenchDraft,
  validateWorkbench,
} from "../model/datasetWorkbench.utils";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

const AUTO_PREVIEW_DELAY_MS = 450;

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
      return fields ? restoreWorkbenchDraft(fields) : null;
    },
    datasetWorkbenchDraftKey(accountId),
  );
  useWorkflowDraft(restoredDraft, clearPersistedDraft);
  const [previewState, setPreviewState] = useState<DatasetWorkbenchPreviewState>({
    preview: null,
    status: DatasetWorkbenchPreviewStatus.IDLE,
    error: null,
  });
  const [localError, setLocalError] = useState<string | null>(null);
  const [createSummary, setCreateSummary] = useState<string | null>(null);
  const previewVersion = useRef(0);

  useTriggeredEffect([draftKey], [], () => {
    setPreviewState({ preview: null, status: DatasetWorkbenchPreviewStatus.IDLE, error: null });
    setCreateSummary(null);
  });

  useEffect(() => {
    setDraft((current) =>
      current.modelFamily === workflowMode
        ? current
        : {
            ...current,
            modelFamily: workflowMode,
            horizonDays:
              workflowMode === MlModelFamily.FAILURE_PREDICTION
                ? current.horizonDays
                : DEFAULT_HORIZON_DAYS,
          },
    );
    setPreviewState((current) =>
      current.status === DatasetWorkbenchPreviewStatus.READY ||
      current.status === DatasetWorkbenchPreviewStatus.LOADING
        ? { ...current, status: DatasetWorkbenchPreviewStatus.STALE, error: null }
        : current,
    );
  }, [workflowMode, setDraft]);

  const schedulePreview = useEffectEvent(() => {
    if (!canAutoPreview(draft)) {
      return;
    }
    const handle = window.setTimeout(() => {
      void runPreview();
    }, AUTO_PREVIEW_DELAY_MS);
    return () => window.clearTimeout(handle);
  });
  useTriggeredEffect(
    [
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
    ],
    [],
    () => schedulePreview(),
  );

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
      current.status === DatasetWorkbenchPreviewStatus.READY ||
      current.status === DatasetWorkbenchPreviewStatus.LOADING
        ? { ...current, status: DatasetWorkbenchPreviewStatus.STALE, error: null }
        : current,
    );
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
    setPreviewState((current) => ({
      preview: current.preview,
      status: DatasetWorkbenchPreviewStatus.LOADING,
      error: null,
    }));
    try {
      const response = await previewInternalTelemetryDataset(buildPreviewRequest(draft));
      if (previewVersion.current !== version) {
        return;
      }
      setPreviewState({
        preview: response,
        status: DatasetWorkbenchPreviewStatus.READY,
        error: null,
      });
      setDraft((current) => reconcileDraftWithPreview(current, response));
    } catch (error) {
      if (previewVersion.current !== version) {
        return;
      }
      setPreviewState({
        preview: null,
        status: DatasetWorkbenchPreviewStatus.ERROR,
        error: readableError(error),
      });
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
            deviceType: draft.deviceTypeFilter === ALL_FILTER ? null : draft.deviceTypeFilter,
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
    setPreviewState({ preview: null, status: DatasetWorkbenchPreviewStatus.IDLE, error: null });
  }

  return (
    <form className="panel dataset-workbench" data-draft-id="dataset-workbench" onSubmit={submit}>
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["dataset:create"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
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
          {previewState.status === DatasetWorkbenchPreviewStatus.READY && previewState.preview
            ? codeLabel(previewState.preview.status)
            : codeLabel(previewState.status)}
        </span>
      </div>
      {localError && <div className="error-message">{localError}</div>}
      {previewState.error && <div className="error-message">{previewState.error}</div>}
      {restoredDraft && (
        <div className="warning-message">{t("features.restoredUnsavedDatasetDraft")}</div>
      )}
      {createSummary && <div className="success-message">{createSummary}</div>}

      <DatasetScopeControls
        draft={draft}
        onPatch={patchDraft}
        onModelFamilyChange={onWorkflowModeChange}
      />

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
        <DatasetQualityControls draft={draft} onPatch={patchDraft} />
        {validation.createDisabledReason && (
          <div className="warning-message">{validation.createDisabledReason}</div>
        )}
        <div className="action-row action-row-start">
          <button
            className="ghost-button"
            disabled={previewState.status === DatasetWorkbenchPreviewStatus.LOADING}
            onClick={() => void runPreview()}
            type="button"
          >
            {previewState.status === DatasetWorkbenchPreviewStatus.LOADING
              ? t("features.previewing")
              : previewState.status === DatasetWorkbenchPreviewStatus.STALE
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

function readableError(error: unknown) {
  if (error instanceof Error && error.message.trim()) {
    if (error instanceof ApiError && error.status === HttpStatus.SERVICE_UNAVAILABLE) {
      return t("features.datasetPreviewIsTemporarilyUnavailableIfTheSelectedRange", {
        value0: maxPreviewRangeDays,
      });
    }
    return error.message;
  }
  return t("features.datasetPreviewIsUnavailableTryAgainAfterDependenciesRecover");
}
