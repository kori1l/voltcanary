import { isOneOf } from "../../../shared/valueMembership";
import { MlDatasetStatus } from "../../../analytics/mlModuleApi";
import { MlModelFamily } from "../../../analytics/mlModuleApi";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import {
  createInternalTelemetryDataset,
  MlDatasetDetail,
  MlDatasetSummary,
  MlFeatureSnapshotResponse,
  MlInternalDatasetResponse,
  MlLifecycleStatusFilter,
} from "../../../analytics/mlModuleApi";
import { Device } from "../../../devices/devicesApi";
import { DatasetWorkbench } from "../../../features/ml-datasets/components/DatasetWorkbench";
import { DatasetWorkbenchDefaults } from "../../../features/ml-datasets/model/datasetWorkbench.types";
import {
  WorkflowMode,
  FeatureSnapshotConfig,
  DatasetLifecycleKind,
  ArchiveDeleteAction,
  defaultFeatureFamilies,
  splitList,
  humanizeKey,
  formatQualityValue,
} from "../model/mlConsolePresentation";
import { StatusFilterSelect } from "./MlLifecycleFilter";

export function DatasetsTab(props: {
  accountId: string;
  refreshRecords?: () => Promise<unknown>;
  isGeneratingSnapshot?: boolean;
  datasets: MlDatasetSummary[];
  paging?: { page: number; hasMore: boolean; loading: boolean; selectPage: (page: number) => void };
  datasetsAvailable?: boolean;
  devices: Device[];
  detail: MlDatasetDetail | null;
  featureSnapshots: MlFeatureSnapshotResponse[];
  workflowMode: WorkflowMode;
  statusFilter: MlLifecycleStatusFilter;
  onCreateInternalDataset: (
    body: Parameters<typeof createInternalTelemetryDataset>[0],
  ) => Promise<MlInternalDatasetResponse>;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  onGenerateFeatureSnapshot: (body: FeatureSnapshotConfig) => Promise<void>;
  onLifecycle: (
    kind: DatasetLifecycleKind,
    id: string,
    action: ArchiveDeleteAction,
    label: string,
  ) => Promise<void>;
  isLifecyclePending?: (kind: string, id: string, action: string) => boolean;
  onSelect: (datasetVersionId: string) => Promise<void>;
  onWorkflowModeChange: (mode: WorkflowMode) => void;
}) {
  const { t } = useTranslation();
  const [modelFamily, setModelFamily] = useState<WorkflowMode>(props.workflowMode);
  const [horizonDays, setHorizonDays] = useState(30);
  const [featureTemplateId, setFeatureTemplateId] = useState("generic-appliance");
  const [featureTemplateVersion, setFeatureTemplateVersion] = useState("template-v1");
  const [rollingWindowSize, setRollingWindowSize] = useState(6);
  const [missingGapSeconds, setMissingGapSeconds] = useState(21600);
  const [featureFamiliesText, setFeatureFamiliesText] = useState(
    defaultFeatureFamilies(MlModelFamily.ANOMALY_DETECTION).join("\n"),
  );
  const selectedDatasetVersionId = props.detail?.dataset.datasetVersionId ?? "";
  const detailSnapshots = props.featureSnapshots.filter(
    (snapshot) => snapshot.datasetVersionId === selectedDatasetVersionId,
  );

  useEffect(() => {
    setModelFamily(props.workflowMode);
    setFeatureFamiliesText(defaultFeatureFamilies(props.workflowMode).join("\n"));
  }, [props.workflowMode]);

  function applyWorkbenchDefaults(defaults: DatasetWorkbenchDefaults) {
    setModelFamily(defaults.modelFamily);
    props.onWorkflowModeChange(defaults.modelFamily);
    setHorizonDays(defaults.horizonDays ?? 30);
    setFeatureFamiliesText(defaultFeatureFamilies(defaults.modelFamily).join("\n"));
  }

  function chooseModelFamily(nextModelFamily: WorkflowMode) {
    setModelFamily(nextModelFamily);
    props.onWorkflowModeChange(nextModelFamily);
    setFeatureFamiliesText(defaultFeatureFamilies(nextModelFamily).join("\n"));
  }

  function generateSnapshot() {
    if (!selectedDatasetVersionId) return;
    if (modelFamily === MlModelFamily.FAILURE_PREDICTION && (!horizonDays || horizonDays < 1)) {
      return;
    }
    void props.onGenerateFeatureSnapshot({
      datasetVersionId: selectedDatasetVersionId,
      featureSetVersion: "feature-set-v1",
      codeConfigVersion: "analytics-feature-pipeline-v1",
      rollingWindowSize,
      missingGapSeconds,
      enabledFeatureFamilies: splitList(featureFamiliesText),
      modelFamily,
      horizonDays: modelFamily === MlModelFamily.FAILURE_PREDICTION ? horizonDays : null,
      featureTemplateId,
      featureTemplateVersion,
    });
  }

  return (
    <div className="ml-datasets-workspace">
      {props.accountId === "unknown-account" ? (
        <p role="status">{t("features.loadingAccountContextBeforeEditingTheDatasetDraft")}</p>
      ) : (
        <DatasetWorkbench
          accountId={props.accountId}
          existingDatasets={props.datasets}
          refreshRecords={props.refreshRecords}
          devices={props.devices}
          workflowMode={props.workflowMode}
          onCreate={props.onCreateInternalDataset}
          onCreatedFromWorkbench={applyWorkbenchDefaults}
          onWorkflowModeChange={props.onWorkflowModeChange}
        />
      )}
      <div className="ml-datasets-secondary-grid">
        <section className="panel">
          <div className="section-header">
            <div>
              <h2>{t("features.datasetVersions")}</h2>
              <p>{t("features.validationStatusLineageAndFeaturePreparation")}</p>
            </div>
            <StatusFilterSelect
              label={t("features.datasetStatusFilter")}
              value={props.statusFilter}
              onChange={props.onFilterChange}
            />
          </div>
          {props.datasetsAvailable === false ? (
            <p>{t("features.datasetRecordsUnavailableOrLoading")}</p>
          ) : props.datasets.length === 0 ? (
            <div className="empty-state">
              {t("features.noDatasetsHaveBeenCreatedOrImportedYet")}
            </div>
          ) : (
            <div className="ml-table">
              {props.datasets.map((dataset) => (
                <button
                  className="ml-table-row"
                  key={dataset.datasetVersionId}
                  onClick={() => void props.onSelect(dataset.datasetVersionId)}
                  type="button"
                >
                  <Trans
                    i18nKey="features.v6"
                    values={{
                      value0: dataset.name,
                      value1: dataset.sourceType,
                      value2: dataset.status,
                      value3: dataset.version,
                    }}
                    components={{
                      part0: <strong />,
                      part1: <span />,
                      part2: <span />,
                      part3: <span />,
                    }}
                  />
                </button>
              ))}
            </div>
          )}
          {props.paging ? (
            <div className="button-row" aria-label={t("features.datasetPages")}>
              <button
                type="button"
                disabled={props.paging.loading || props.paging.page === 0}
                onClick={() => props.paging!.selectPage(props.paging!.page - 1)}
              >
                {t("features.previousDatasets")}
              </button>
              <span>
                <Trans i18nKey="features.page" values={{ value0: props.paging.page + 1 }} />
              </span>
              <button
                type="button"
                disabled={props.paging.loading || !props.paging.hasMore}
                onClick={() => props.paging!.selectPage(props.paging!.page + 1)}
              >
                {t("features.nextDatasets")}
              </button>
            </div>
          ) : null}
        </section>
        <section className="panel ml-datasets-detail-panel">
          <div className="section-header">
            <div>
              <h2>{t("features.datasetDetail")}</h2>
              <p>{t("features.validationReportsAndDeterministicLineage")}</p>
            </div>
          </div>
          {!props.detail ? (
            <div className="empty-state">
              {t("features.selectADatasetVersionToInspectValidationAndLineage")}
            </div>
          ) : (
            <>
              <dl className="detail-list">
                <div>
                  <dt>{t("devices.status")}</dt>
                  <dd>{props.detail.dataset.status}</dd>
                </div>
                <div>
                  <dt>{t("features.versionId")}</dt>
                  <dd className="mono-value">{props.detail.dataset.datasetVersionId}</dd>
                </div>
                <div>
                  <dt>{t("features.split")}</dt>
                  <dd>{props.detail.dataset.splitStrategy}</dd>
                </div>
                <div>
                  <dt>{t("features.featureConfig")}</dt>
                  <dd>{props.detail.dataset.featureConfigVersion}</dd>
                </div>
                <div>
                  <dt>{t("features.artifactUri")}</dt>
                  <dd className="mono-value">
                    {props.detail.dataset.artifactUri ?? t("features.noExternalArtifact")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.artifactHash")}</dt>
                  <dd className="mono-value">
                    {props.detail.dataset.artifactHash ??
                      props.detail.dataset.dataHash ??
                      t("aiAgent.unavailable")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.immutableRows")}</dt>
                  <dd className="mono-value">
                    {props.detail.dataset.immutableRowReference ?? t("aiAgent.unavailable")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.failureReason")}</dt>
                  <dd>{props.detail.dataset.failureReason ?? t("features.none")}</dd>
                </div>
              </dl>
              <div className="action-row action-row-start">
                <button
                  className="ghost-button"
                  disabled={props.isLifecyclePending?.(
                    "dataset",
                    props.detail!.dataset.datasetVersionId,
                    "archive",
                  )}
                  onClick={() =>
                    void props.onLifecycle(
                      "dataset",
                      props.detail!.dataset.datasetVersionId,
                      "archive",
                      props.detail!.dataset.name,
                    )
                  }
                  type="button"
                >
                  {t("features.archiveDataset")}
                </button>
                {isOneOf(props.detail.dataset.status, [
                  MlDatasetStatus.DRAFT,
                  MlDatasetStatus.FAILED,
                ]) && (
                  <button
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(
                      "dataset",
                      props.detail!.dataset.datasetVersionId,
                      "delete",
                    )}
                    onClick={() =>
                      void props.onLifecycle(
                        "dataset",
                        props.detail!.dataset.datasetVersionId,
                        "delete",
                        props.detail!.dataset.name,
                      )
                    }
                    type="button"
                  >
                    {t("features.deleteDataset")}
                  </button>
                )}
              </div>
              <h3>{t("devices.validation")}</h3>
              {props.detail.validationReports.map((report) => (
                <div className="ml-readout" key={report.id}>
                  <strong>{report.summary}</strong>
                  <span>
                    <Trans
                      i18nKey="features.acceptedRejectedWarnings"
                      values={{
                        value0: report.acceptedRows,
                        value1: report.rejectedRows,
                        value2: report.warningCount,
                      }}
                    />
                  </span>
                  {Object.keys(report.rejectedReasons ?? {}).length > 0 && (
                    <dl className="ml-quality-grid">
                      {Object.entries(report.rejectedReasons).map(([reason, count]) => (
                        <div key={reason}>
                          <dt>{humanizeKey(reason)}</dt>
                          <dd>
                            <Trans i18nKey="features.rejectedRows2" values={{ value0: count }} />
                          </dd>
                        </div>
                      ))}
                    </dl>
                  )}
                  {Object.keys(report.qualityProfile ?? {}).length > 0 && (
                    <dl className="ml-quality-grid">
                      {Object.entries(report.qualityProfile).map(([key, value]) => (
                        <div key={key}>
                          <dt>{humanizeKey(key)}</dt>
                          <dd>{formatQualityValue(value)}</dd>
                        </div>
                      ))}
                    </dl>
                  )}
                </div>
              ))}
              <h3>{t("features.lineage")}</h3>
              {props.detail.lineage.map((lineage) => (
                <div className="ml-readout" key={lineage.id}>
                  <strong>{lineage.sourceReference}</strong>
                  <span className="mono-value">{lineage.contentHash}</span>
                </div>
              ))}
              <section className="ml-inline-panel">
                <h3>{t("features.featureSnapshot")}</h3>
                <div className="ml-form-grid">
                  <label>
                    {t("design.modelFamily")}{" "}
                    <select
                      value={modelFamily}
                      onChange={(event) =>
                        chooseModelFamily(event.target.value as typeof modelFamily)
                      }
                    >
                      <option value="ANOMALY_DETECTION">{t("features.anomalyDetection")}</option>
                      <option value="FAILURE_PREDICTION">{t("design.failurePrediction")}</option>
                    </select>
                  </label>
                  <label>
                    {t("features.featureTemplate")}{" "}
                    <select
                      value={featureTemplateId}
                      onChange={(event) => setFeatureTemplateId(event.target.value)}
                    >
                      <option value="generic-appliance">{t("devices.genericAppliance")}</option>
                      <option value="fridge-freezer">{t("features.fridgeFreezer")}</option>
                    </select>
                  </label>
                  <label>
                    {t("features.templateVersion")}{" "}
                    <input
                      value={featureTemplateVersion}
                      onChange={(event) => setFeatureTemplateVersion(event.target.value)}
                    />
                  </label>
                  <label>
                    {t("features.rollingWindow")}{" "}
                    <input
                      min="1"
                      type="number"
                      value={rollingWindowSize}
                      onChange={(event) => setRollingWindowSize(Number(event.target.value))}
                    />
                  </label>
                  <label>
                    {t("features.maxGapSeconds")}{" "}
                    <input
                      min="1"
                      type="number"
                      value={missingGapSeconds}
                      onChange={(event) => setMissingGapSeconds(Number(event.target.value))}
                    />
                  </label>
                  {modelFamily === MlModelFamily.FAILURE_PREDICTION && (
                    <label>
                      {t("features.snapshotHorizonDays")}{" "}
                      <input
                        min="1"
                        max="365"
                        type="number"
                        value={horizonDays}
                        onChange={(event) => setHorizonDays(Number(event.target.value))}
                        required
                      />
                    </label>
                  )}
                </div>
                {modelFamily === MlModelFamily.FAILURE_PREDICTION && (
                  <div className="ml-readout">
                    <strong>{t("features.failureFeatureSnapshot")}</strong>
                    <span>
                      {t("features.useTheSameHorizonAsGeneratedLabelsAndFailurePrediction")}
                    </span>
                  </div>
                )}
                <label>
                  {t("features.featureFamilies")}{" "}
                  <textarea
                    className="ml-compact-editor"
                    value={featureFamiliesText}
                    onChange={(event) => setFeatureFamiliesText(event.target.value)}
                  />
                </label>
                <div className="action-row action-row-start">
                  <button
                    className="primary-button"
                    disabled={
                      props.isGeneratingSnapshot ||
                      (modelFamily === MlModelFamily.FAILURE_PREDICTION &&
                        (!horizonDays || horizonDays < 1))
                    }
                    onClick={generateSnapshot}
                    type="button"
                  >
                    {t("features.generateFeatureSnapshot")}
                  </button>
                </div>
                {detailSnapshots.length === 0 ? (
                  <div className="empty-state">
                    {t("features.noFeatureSnapshotsGeneratedForThisDatasetYet")}
                  </div>
                ) : (
                  detailSnapshots.map((snapshot) => (
                    <div className="ml-readout" key={snapshot.id}>
                      <FeatureSnapshotSummary snapshot={snapshot} />
                      <div className="action-row action-row-start">
                        <button
                          aria-label={t("features.archiveSnapshotValue", { value0: snapshot.id })}
                          className="ghost-button"
                          disabled={props.isLifecyclePending?.("snapshot", snapshot.id, "archive")}
                          onClick={() =>
                            void props.onLifecycle(
                              "snapshot",
                              snapshot.id,
                              "archive",
                              "feature snapshot",
                            )
                          }
                          type="button"
                        >
                          {t("features.archiveSnapshot")}
                        </button>
                        <button
                          aria-label={t("features.deleteSnapshotValue", { value0: snapshot.id })}
                          className="ghost-button"
                          disabled={props.isLifecyclePending?.("snapshot", snapshot.id, "delete")}
                          onClick={() =>
                            void props.onLifecycle(
                              "snapshot",
                              snapshot.id,
                              "delete",
                              "feature snapshot",
                            )
                          }
                          type="button"
                        >
                          {t("features.deleteSnapshot")}
                        </button>
                      </div>
                    </div>
                  ))
                )}
              </section>
            </>
          )}
        </section>
      </div>
    </div>
  );
}

function FeatureSnapshotSummary({ snapshot }: { snapshot: MlFeatureSnapshotResponse }) {
  const { t } = useTranslation();
  return (
    <div className={snapshot.rejectedRowCount > 0 ? "warning-message" : "success-message"}>
      <dl className="detail-list">
        <div>
          <dt>{t("features.snapshotId")}</dt>
          <dd className="mono-value">{snapshot.id}</dd>
        </div>
        <div>
          <dt>{t("features.family")}</dt>
          <dd>{snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION}</dd>
        </div>
        <div>
          <dt>{t("features.horizon")}</dt>
          <dd>
            {snapshot.horizonDays ? `${snapshot.horizonDays} days` : t("features.notRequired")}
          </dd>
        </div>
        <div>
          <dt>{t("features.rows")}</dt>
          <dd>
            <Trans
              i18nKey="features.readyRejected"
              values={{ value0: snapshot.rowCount, value1: snapshot.rejectedRowCount }}
            />
          </dd>
        </div>
        <div>
          <dt>{t("features.featureSchemaHash")}</dt>
          <dd className="mono-value">{snapshot.featureSchemaHash}</dd>
        </div>
        <div>
          <dt>{t("features.featureDataHash")}</dt>
          <dd className="mono-value">{snapshot.featureDataHash ?? t("features.pending")}</dd>
        </div>
        <div>
          <dt>{t("features.featureConfigHash")}</dt>
          <dd className="mono-value">{snapshot.featureConfigHash ?? t("features.pending")}</dd>
        </div>
        <div>
          <dt>{t("features.artifactUri")}</dt>
          <dd className="mono-value">{snapshot.artifactUri}</dd>
        </div>
        <div>
          <dt>{t("features.immutableRows")}</dt>
          <dd className="mono-value">
            {snapshot.immutableRowReference ?? t("aiAgent.unavailable")}
          </dd>
        </div>
        <div>
          <dt>{t("features.template")}</dt>
          <dd>
            {snapshot.featureTemplateId ?? "generic-appliance"} /{" "}
            {snapshot.featureTemplateVersion ?? "template-v1"}
          </dd>
        </div>
      </dl>
    </div>
  );
}
