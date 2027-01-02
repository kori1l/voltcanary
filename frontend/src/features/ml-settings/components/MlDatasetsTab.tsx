import { codeLabel } from "../../../shared/codeLabel";
import { UNKNOWN_ACCOUNT_ID } from "../../../components/scopedDrafts";
import {
  MlLifecycleAction,
  type MlArchiveOrDelete,
} from "../../../analytics/mlLifecycleActionContract";
import { isOneOf } from "../../../shared/valueMembership";
import {
  MlDatasetStatus,
  type MlDatasetDetail,
  type MlDatasetSummary,
  type MlInternalDatasetResponse,
} from "../../../analytics/mlDatasetContract";
import { createInternalTelemetryDataset } from "../../../analytics/mlDatasetsApi";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { Trans, useTranslation } from "react-i18next";
import { Device } from "../../../devices/devicesApi";
import { DatasetWorkbench } from "../../../features/ml-datasets/components/DatasetWorkbench";
import {
  WorkflowMode,
  FeatureSnapshotConfig,
  DatasetLifecycleKind,
} from "../model/mlConsolePresentation";
import { humanizeKey, formatQualityValue } from "../model/metricPresentation";
import { DatasetVersionList, type DatasetPaging } from "./DatasetVersionList";
import { FeatureSnapshotPanel } from "./FeatureSnapshotPanel";
import { useFeatureSnapshotDraft } from "../hooks/useFeatureSnapshotDraft";

export function DatasetsTab(props: {
  accountId: string;
  refreshRecords?: () => Promise<unknown>;
  isGeneratingSnapshot?: boolean;
  datasets: MlDatasetSummary[];
  paging?: DatasetPaging;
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
    action: MlArchiveOrDelete,
    label: string,
  ) => Promise<void>;
  isLifecyclePending?: (kind: string, id: string, action: string) => boolean;
  onSelect: (datasetVersionId: string) => Promise<void>;
  onWorkflowModeChange: (mode: WorkflowMode) => void;
}) {
  const { t } = useTranslation();
  const { detail } = props;
  const snapshotDraft = useFeatureSnapshotDraft(props.workflowMode, props.onWorkflowModeChange);

  return (
    <div className="ml-datasets-workspace">
      {props.accountId === UNKNOWN_ACCOUNT_ID ? (
        <p role="status">{t("features.loadingAccountContextBeforeEditingTheDatasetDraft")}</p>
      ) : (
        <DatasetWorkbench
          accountId={props.accountId}
          existingDatasets={props.datasets}
          refreshRecords={props.refreshRecords}
          devices={props.devices}
          workflowMode={props.workflowMode}
          onCreate={props.onCreateInternalDataset}
          onCreatedFromWorkbench={snapshotDraft.applyDefaults}
          onWorkflowModeChange={props.onWorkflowModeChange}
        />
      )}
      <div className="ml-datasets-secondary-grid">
        <DatasetVersionList
          datasets={props.datasets}
          available={props.datasetsAvailable}
          paging={props.paging}
          statusFilter={props.statusFilter}
          onFilterChange={props.onFilterChange}
          onSelect={props.onSelect}
        />
        <section className="panel ml-datasets-detail-panel">
          <div className="section-header">
            <div>
              <h2>{t("features.datasetDetail")}</h2>
              <p>{t("features.validationReportsAndDeterministicLineage")}</p>
            </div>
          </div>
          {!detail ? (
            <div className="empty-state">
              {t("features.selectADatasetVersionToInspectValidationAndLineage")}
            </div>
          ) : (
            <>
              <dl className="detail-list">
                <div>
                  <dt>{t("devices.status")}</dt>
                  <dd>{codeLabel(detail.dataset.status)}</dd>
                </div>
                <div>
                  <dt>{t("features.versionId")}</dt>
                  <dd className="mono-value">{detail.dataset.datasetVersionId}</dd>
                </div>
                <div>
                  <dt>{t("features.split")}</dt>
                  <dd>{codeLabel(detail.dataset.splitStrategy)}</dd>
                </div>
                <div>
                  <dt>{t("features.featureConfig")}</dt>
                  <dd>{detail.dataset.featureConfigVersion}</dd>
                </div>
                <div>
                  <dt>{t("features.artifactUri")}</dt>
                  <dd className="mono-value">
                    {detail.dataset.artifactUri ?? t("features.noExternalArtifact")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.artifactHash")}</dt>
                  <dd className="mono-value">
                    {detail.dataset.artifactHash ??
                      detail.dataset.dataHash ??
                      t("aiAgent.unavailable")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.immutableRows")}</dt>
                  <dd className="mono-value">
                    {detail.dataset.immutableRowReference ?? t("aiAgent.unavailable")}
                  </dd>
                </div>
                <div>
                  <dt>{t("features.failureReason")}</dt>
                  <dd>{detail.dataset.failureReason ?? t("features.none")}</dd>
                </div>
              </dl>
              <div className="action-row action-row-start">
                <button
                  className="ghost-button"
                  disabled={props.isLifecyclePending?.(
                    "dataset",
                    detail.dataset.datasetVersionId,
                    MlLifecycleAction.ARCHIVE,
                  )}
                  onClick={() =>
                    void props.onLifecycle(
                      "dataset",
                      detail.dataset.datasetVersionId,
                      MlLifecycleAction.ARCHIVE,
                      detail.dataset.name,
                    )
                  }
                  type="button"
                >
                  {t("features.archiveDataset")}
                </button>
                {isOneOf(detail.dataset.status, [
                  MlDatasetStatus.DRAFT,
                  MlDatasetStatus.FAILED,
                ]) && (
                  <button
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(
                      "dataset",
                      detail.dataset.datasetVersionId,
                      MlLifecycleAction.DELETE,
                    )}
                    onClick={() =>
                      void props.onLifecycle(
                        "dataset",
                        detail.dataset.datasetVersionId,
                        MlLifecycleAction.DELETE,
                        detail.dataset.name,
                      )
                    }
                    type="button"
                  >
                    {t("features.deleteDataset")}
                  </button>
                )}
              </div>
              <h3>{t("devices.validation")}</h3>
              {detail.validationReports.map((report) => (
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
              {detail.lineage.map((lineage) => (
                <div className="ml-readout" key={lineage.id}>
                  <strong>{lineage.sourceReference}</strong>
                  <span className="mono-value">{lineage.contentHash}</span>
                </div>
              ))}
              <FeatureSnapshotPanel
                draft={snapshotDraft}
                snapshots={props.featureSnapshots.filter(
                  (snapshot) => snapshot.datasetVersionId === detail.dataset.datasetVersionId,
                )}
                generating={props.isGeneratingSnapshot}
                onGenerate={() =>
                  void props.onGenerateFeatureSnapshot(
                    snapshotDraft.request(detail.dataset.datasetVersionId),
                  )
                }
                onLifecycle={props.onLifecycle}
                isLifecyclePending={props.isLifecyclePending}
              />
            </>
          )}
        </section>
      </div>
    </div>
  );
}
