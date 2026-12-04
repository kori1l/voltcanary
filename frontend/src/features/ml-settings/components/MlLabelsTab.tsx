import { MlDatasetStatus } from "../../../analytics/mlModuleApi";
import { MlHorizonLabelGenerationStatus } from "../../../analytics/mlModuleApi";
import i18n from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { EntitySelector } from "../../../components/EntitySelector";
import { TimezoneNote } from "../../../components/TimeDisplay";
import { DEFAULT_METRIC_DEFINITIONS } from "../../../features/telemetry/model/telemetry.constants";
import { FormEvent, useEffect, useRef, useState } from "react";
import {
  correctMlLabel,
  createMlLabel,
  MlDatasetSummary,
  MlLabel,
  MlLabelAudit,
  MlLabelType,
} from "../../../analytics/mlModuleApi";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { Device } from "../../../devices/devicesApi";
import { useHorizonLabelGeneration } from "../../../features/ml-settings/hooks/useHorizonLabelGeneration";
import { useActionConfirmation } from "../../../components/useActionConfirmation";
import { useEntityCommands } from "../../../components/useEntityCommands";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { markWorkflowDraftSaved } from "../../../components/workflowDraftContext";
import { sessionUserId } from "../../../components/scopedDrafts";
import { summarizeLabels, labelOptions, toInstant } from "../model/mlConsolePresentation";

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
  const {
    generationJob,
    generationStatusMessage,
    generationResult,
    generationActive,
    generateLabels,
    refreshGenerationStatus,
  } = useHorizonLabelGeneration({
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
  const scopedAudit = props.audit.filter((item) =>
    scopedLabels.some((label) => label.id === item.labelId),
  );
  const coverage = summarizeLabels(scopedLabels);

  return (
    <div className="ml-workflow-grid">
      {labelConfirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["label:create"]?.phase === "unknown-result" ? (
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
                  {value.replace(/_/g, " ")}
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
        <section className="ml-inline-panel">
          <h3>{t("features.horizonLabels")}</h3>
          <div className="ml-form-grid">
            <label>
              {t("features.horizonDays")}{" "}
              <input
                min="1"
                max="365"
                type="number"
                value={horizonDays}
                onChange={(event) => {
                  setHorizonDays(Number(event.target.value));
                  props.onHorizonChange?.(Number(event.target.value));
                }}
              />
            </label>
            <label className="checkbox-label">
              <input
                checked={includePreventiveMaintenance}
                onChange={(event) => setIncludePreventiveMaintenance(event.target.checked)}
                type="checkbox"
              />{" "}
              {t("features.includePreventiveMaintenance")}
            </label>
          </div>
          <div className="action-row action-row-start">
            <button
              className="ghost-button"
              disabled={generationActive}
              onClick={() => void generateLabels()}
              type="button"
            >
              {generationActive
                ? t("features.generationActive")
                : generationJob?.status === MlHorizonLabelGenerationStatus.FAILED
                  ? t("features.retryHorizonLabels")
                  : t("features.generateHorizonLabels")}
            </button>
            {generationJob && (
              <button
                className="ghost-button"
                onClick={() => void refreshGenerationStatus()}
                type="button"
              >
                {t("features.checkGenerationStatus")}
              </button>
            )}
          </div>
          {generationStatusMessage && (
            <div
              className={
                generationJob?.status === MlHorizonLabelGenerationStatus.COMPLETED
                  ? "success-message"
                  : "warning-message"
              }
            >
              {generationStatusMessage}
            </div>
          )}
          {generationJob && (
            <dl className="ml-quality-grid">
              <div>
                <dt>{t("devices.status")}</dt>
                <dd>{generationJob.status}</dd>
              </div>
              <div>
                <dt>{t("devices.job")}</dt>
                <dd className="mono-value">{generationJob.jobId}</dd>
              </div>
              <div>
                <dt>{t("features.submitted")}</dt>
                <dd>{new Date(generationJob.submittedAt).toLocaleString(i18n.resolvedLanguage)}</dd>
              </div>
              <div>
                <dt>{t("features.progress")}</dt>
                <dd>
                  {generationJob.progress === null
                    ? t("aiAgent.unavailable")
                    : `${generationJob.progress}%`}
                </dd>
              </div>
              <div>
                <dt>{t("features.generationScope")}</dt>
                <dd>
                  <Trans
                    i18nKey="features.dayHorizon2"
                    values={{
                      value0:
                        props.datasets.find(
                          (dataset) => dataset.datasetVersionId === generationJob.datasetVersionId,
                        )?.name ?? t("features.datasetContextUnavailable"),
                      value1: generationJob.horizonDays,
                    }}
                  />
                </dd>
              </div>
            </dl>
          )}
          {generationResult && (
            <dl className="ml-quality-grid">
              <div>
                <dt>{t("features.generated")}</dt>
                <dd>{generationResult.generatedLabels}</dd>
              </div>
              <div>
                <dt>{t("features.positive2")}</dt>
                <dd>{generationResult.positiveLabels}</dd>
              </div>
              <div>
                <dt>{t("features.normal3")}</dt>
                <dd>{generationResult.normalLabels}</dd>
              </div>
              <div>
                <dt>{t("features.unobservable2")}</dt>
                <dd>{generationResult.unobservableRows}</dd>
              </div>
              <div>
                <dt>{t("features.lineage")}</dt>
                <dd className="mono-value">{generationResult.lineageHash}</dd>
              </div>
            </dl>
          )}
        </section>
      </form>
      <section className="panel">
        <h2>{t("features.datasetLabels")}</h2>
        {scopedLabels.length > 0 && (
          <dl className="ml-quality-grid">
            <div>
              <dt>{t("features.labelCoverage")}</dt>
              <dd>
                <Trans i18nKey="features.labels3" values={{ value0: scopedLabels.length }} />
              </dd>
            </div>
            <div>
              <dt>{t("features.positiveLabels")}</dt>
              <dd>{coverage.positive}</dd>
            </div>
            <div>
              <dt>{t("features.outcomeLabels")}</dt>
              <dd>{coverage.outcome}</dd>
            </div>
            <div>
              <dt>{t("features.unknownUnresolved")}</dt>
              <dd>{coverage.unresolved}</dd>
            </div>
            <div>
              <dt>{t("features.falsePositives")}</dt>
              <dd>{coverage.falsePositive}</dd>
            </div>
          </dl>
        )}
        {scopedLabels.length === 0 ? (
          <div className="empty-state">{t("features.noLabelsLoadedForTheSelectedDataset")}</div>
        ) : (
          scopedLabels.map((item) => (
            <div className="ml-model-row" key={item.id}>
              <div>
                <strong>
                  {item.label.replace(/_/g, " ")} / {item.metricName ?? "metric"}
                </strong>
                <span>
                  {props.devices.find((device) => device.id === item.deviceId)?.name ??
                    item.externalDeviceKey ??
                    t("features.deviceContextUnavailable")}{" "}
                  / {item.source} / {item.reason ?? t("features.noReason")}
                </span>
                <small>
                  {new Date(item.labelStartAt).toLocaleString(i18n.resolvedLanguage)} -{" "}
                  {new Date(item.labelEndAt).toLocaleString(i18n.resolvedLanguage)}
                </small>
                {item.lineageHash && (
                  <small className="mono-value">
                    <Trans
                      i18nKey="features.h3"
                      values={{
                        value0: item.horizonDays,
                        value1: item.generationVersion,
                        value2: item.lineageHash,
                      }}
                    />
                  </small>
                )}
              </div>
              <div className="action-row">
                <select
                  disabled={commands.isPending(`label:${item.id}:correct`)}
                  aria-label={t("features.correctLabelValue", { value0: item.id })}
                  value={item.label}
                  onChange={(event) => void correct(item, event.target.value as MlLabelType)}
                >
                  {labelOptions.map((value) => (
                    <option key={value} value={value}>
                      {value}
                    </option>
                  ))}
                </select>
                <button
                  className="ghost-button"
                  onClick={() => void props.onAudit(item.id)}
                  type="button"
                >
                  {t("features.audit")}
                </button>
                <button
                  className="ghost-button"
                  disabled={props.isDeletePending?.(item.id)}
                  onClick={() => void props.onDelete(item)}
                  type="button"
                >
                  {t("devices.delete")}
                </button>
              </div>
            </div>
          ))
        )}
        {scopedAudit.length > 0 && (
          <>
            <h3>{t("features.auditTrail")}</h3>
            {scopedAudit.map((item) => (
              <div className="ml-readout" key={item.id}>
                <strong>
                  {item.previousLabel ?? "NEW"} {"->"} {item.newLabel}
                </strong>
                <span>
                  {item.reason ?? t("features.noReason")} /{" "}
                  {new Date(item.editedAt).toLocaleString(i18n.resolvedLanguage)}
                </span>
              </div>
            ))}
          </>
        )}
      </section>
    </div>
  );
}
