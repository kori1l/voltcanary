import { codeLabel } from "../../../shared/codeLabel";
import { CommandPhase, useEntityCommands } from "../../../components/useEntityCommands";
import { MlDatasetStatus, type MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import {
  correctMlLabel,
  createMlLabel,
  type MlLabel,
  type MlLabelAudit,
  MlLabelType,
} from "../../../analytics/mlLabelsApi";
import { Trans, useTranslation } from "react-i18next";
import { EntitySelector } from "../../../components/EntitySelector";
import { TimezoneNote } from "../../../components/TimeDisplay";
import { DEFAULT_METRIC_DEFINITIONS } from "../../../features/telemetry/model/telemetry.constants";
import { FormEvent, useEffect, useRef, useState } from "react";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { Device } from "../../../devices/devicesApi";
import { useHorizonLabelGeneration } from "../../../features/ml-settings/hooks/useHorizonLabelGeneration";
import { useActionConfirmation } from "../../../components/useActionConfirmation";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { markWorkflowDraftSaved } from "../../../components/workflowDraftContext";
import { sessionUserId } from "../../../components/scopedDrafts";
import { DatasetLabelList } from "./DatasetLabelList";
import { HorizonLabelGeneration } from "./HorizonLabelGeneration";
import { labelOptions, toInstant } from "../model/mlConsolePresentation";

export function LabelsTab(props: {
  selectedDatasetVersionId?: string;
  selectedHorizonDays?: number | null;
  onSelectionChange?: (datasetVersionId: string) => void;
  onHorizonChange?: (horizonDays: number) => void;
  devices: Device[];
  audit: MlLabelAudit[];
  datasets: MlDatasetSummary[];
  labels: MlLabel[];
  onAudit: (labelId: string) => Promise<void>;
  onChanged: (datasetVersionId: string) => Promise<void>;
  onConfirmed?: () => void;
  onDelete: (label: MlLabel) => Promise<void>;
  isDeletePending?: (id: string) => boolean;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const commands = useEntityCommands();
  const submittedLabel = useRef<{
    dataset: string;
    metric: string;
    label: string;
    from: number;
    to: number;
  } | null>(null);
  const readyDatasets = props.datasets.filter(
    (dataset) => dataset.status === MlDatasetStatus.READY,
  );
  const [datasetVersionId, setDatasetVersionId] = useState("");
  const [deviceId, setDeviceId] = useState("");
  const [externalDeviceKey, setExternalDeviceKey] = useState("external-device-1");
  const [metricName, setMetricName] = useState("activePowerW");
  const [labelStartAt, setLabelStartAt] = useState("2026-07-01T00:00");
  const [labelEndAt, setLabelEndAt] = useState("2026-07-01T01:00");
  const [label, setLabel] = useState<MlLabelType>(MlLabelType.ANOMALY);
  const [reason, setReason] = useState(t("features.operatorReview"));
  const labelConfirmation = useActionConfirmation();
  const [horizonDays, setHorizonDays] = useState(30);
  const [includePreventiveMaintenance, setIncludePreventiveMaintenance] = useState(false);
  const generation = useHorizonLabelGeneration({
    accountId:
      props.datasets.find((dataset) => dataset.datasetVersionId === datasetVersionId)?.accountId ??
      (props.datasets.some((dataset) => dataset.datasetVersionId === datasetVersionId)
        ? sessionUserId()
        : null),
    datasetVersionId,
    horizonDays,
    includePreventiveMaintenance,
    onChanged: props.onChanged,
    setError: props.setError,
  });

  useEffect(() => {
    if (props.selectedDatasetVersionId !== undefined) {
      setDatasetVersionId(props.selectedDatasetVersionId);
      return;
    }
    if (!datasetVersionId && readyDatasets[0]) {
      setDatasetVersionId(readyDatasets[0].datasetVersionId);
    }
  }, [datasetVersionId, readyDatasets, props.selectedDatasetVersionId]);
  useEffect(() => {
    if (props.selectedHorizonDays) setHorizonDays(props.selectedHorizonDays);
  }, [props.selectedHorizonDays]);

  async function loadLabels(nextDatasetVersionId = datasetVersionId) {
    if (!nextDatasetVersionId) {
      props.setError(t("features.selectADatasetVersionBeforeReviewingLabels"));
      return;
    }
    try {
      await props.onChanged(nextDatasetVersionId);
    } catch (error) {
      props.setError(safeMlError(error));
    }
  }

  async function create(e: FormEvent) {
    e.preventDefault();
    if (!datasetVersionId) {
      props.setError(t("features.selectADatasetVersionBeforeCreatingLabels"));
      return;
    }
    const from = Date.parse(labelStartAt),
      to = Date.parse(labelEndAt);
    if (!Number.isFinite(from) || !Number.isFinite(to) || from >= to) {
      props.setError(t("features.chooseAValidLabelIntervalWithItsEndAfter"));
      return;
    }
    submittedLabel.current = { dataset: datasetVersionId, metric: metricName, label, from, to };
    const payload = {
      datasetVersionId,
      deviceId: deviceId.trim() || null,
      externalDeviceKey: externalDeviceKey.trim() || null,
      metricName: metricName.trim() || null,
      labelStartAt: toInstant(labelStartAt),
      labelEndAt: toInstant(labelEndAt),
      label,
      reason,
    };
    await commands.run("label:create", {
      label: t("features.createManualLabel"),
      nonIdempotent: true,
      mutate: () => createMlLabel(payload),
      onCommitted: () => {
        props.onConfirmed?.();
        markWorkflowDraftSaved("ml-label");
      },
      refresh: () => props.onChanged(datasetVersionId),
    });
  }

  async function correct(item: MlLabel, nextLabel: MlLabelType) {
    let correctionReason = "";
    await commands.run(`label:${item.id}:correct`, {
      label: t("features.correctLabel"),
      review: async () => {
        const answer = await labelConfirmation.confirm({
          title: t("features.correctLabel"),
          object: `${item.label} → ${nextLabel}`,
          impact: t("features.updatesTheOperatorLabelAndRecordsAnAuditEntry"),
          reasonRequired: true,
        });
        correctionReason = answer ?? "";
        return answer !== null;
      },
      mutate: () => correctMlLabel(item.id, { label: nextLabel, reason: correctionReason }),
      onCommitted: () => props.onConfirmed?.(),
      refresh: () => props.onChanged(item.datasetVersionId),
    });
  }

  const scopedLabels = props.labels.filter((item) => item.datasetVersionId === datasetVersionId);

  return (
    <div className="ml-workflow-grid">
      {labelConfirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["label:create"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
        <div>
          <p>{t("features.reviewCurrentLabelRecordsBeforeCreatingAnotherLabel")}</p>
          {scopedLabels
            .filter(
              (item) =>
                submittedLabel.current &&
                item.datasetVersionId === submittedLabel.current.dataset &&
                item.label === submittedLabel.current.label &&
                item.metricName === submittedLabel.current.metric &&
                Date.parse(item.labelStartAt) === submittedLabel.current.from &&
                Date.parse(item.labelEndAt) === submittedLabel.current.to,
            )
            .map((item) => (
              <button
                type="button"
                key={item.id}
                onClick={() => commands.reconcile("label:create", item)}
              >
                <Trans
                  i18nKey="features.useMatchingLabel2"
                  values={{ value0: item.id, value1: item.label }}
                />
              </button>
            ))}
        </div>
      ) : null}
      <form className="panel ml-workflow-form" data-draft-id="ml-label" onSubmit={create}>
        <div className="section-header">
          <div>
            <h2>{t("features.labelReview")}</h2>
            <p>{t("features.manualCorrectionsAreAuditLoggedForRetrainingLineage")}</p>
          </div>
        </div>
        <label>
          {t("features.datasetVersion")}{" "}
          <select
            value={datasetVersionId}
            onChange={(event) => {
              setDatasetVersionId(event.target.value);
              props.onSelectionChange?.(event.target.value);
              void loadLabels(event.target.value);
            }}
          >
            <option value="">{t("features.selectDataset")}</option>
            {readyDatasets.map((dataset) => (
              <option key={dataset.datasetVersionId} value={dataset.datasetVersionId}>
                <Trans
                  i18nKey="features.v7"
                  values={{ value0: dataset.name, value1: dataset.version }}
                />
              </option>
            ))}
          </select>
        </label>
        <div className="ml-form-grid">
          <EntitySelector
            label={t("features.labelDevice")}
            value={deviceId}
            onChange={setDeviceId}
            options={props.devices.map((device) => ({ id: device.id, name: device.name }))}
          />
          <label>
            {t("features.externalDeviceKey")}{" "}
            <input
              value={externalDeviceKey}
              onChange={(event) => setExternalDeviceKey(event.target.value)}
            />
          </label>
          <label>
            {t("devices.metric")}{" "}
            <input
              list="label-metrics"
              value={metricName}
              onChange={(event) => setMetricName(event.target.value)}
            />
            <datalist id="label-metrics">
              {DEFAULT_METRIC_DEFINITIONS.map((metric) => (
                <option key={metric.key} value={metric.key}>
                  {metric.name} ({metric.unit})
                </option>
              ))}
            </datalist>
          </label>
          <label>
            {t("devices.label")}{" "}
            <select value={label} onChange={(event) => setLabel(event.target.value as MlLabelType)}>
              {labelOptions.map((value) => (
                <option key={value} value={value}>
                  {codeLabel(value)}
                </option>
              ))}
            </select>
          </label>
          <label>
            {t("devices.start")}{" "}
            <input
              type="datetime-local"
              value={labelStartAt}
              onChange={(event) => setLabelStartAt(event.target.value)}
            />
          </label>
          <label>
            {t("features.end")}{" "}
            <input
              type="datetime-local"
              value={labelEndAt}
              onChange={(event) => setLabelEndAt(event.target.value)}
            />
          </label>
        </div>
        <label>
          {t("components.reason")}{" "}
          <input value={reason} onChange={(event) => setReason(event.target.value)} />
        </label>
        <TimezoneNote />
        <div className="action-row action-row-start">
          <button className="primary-button" disabled={commands.isBlocked("label:create")}>
            {t("features.createManualLabel")}
          </button>
          <button className="ghost-button" onClick={() => void loadLabels()} type="button">
            {t("features.refreshLabels")}
          </button>
        </div>
        <HorizonLabelGeneration
          generation={generation}
          datasets={props.datasets}
          horizonDays={horizonDays}
          onHorizonChange={(days) => {
            setHorizonDays(days);
            props.onHorizonChange?.(days);
          }}
          includePreventiveMaintenance={includePreventiveMaintenance}
          onIncludePreventiveMaintenanceChange={setIncludePreventiveMaintenance}
        />
      </form>
      <DatasetLabelList
        labels={scopedLabels}
        audit={props.audit}
        devices={props.devices}
        commands={commands}
        onCorrect={correct}
        onAudit={props.onAudit}
        onDelete={props.onDelete}
        isDeletePending={props.isDeletePending}
      />
    </div>
  );
}
