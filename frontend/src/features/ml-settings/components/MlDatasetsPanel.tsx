import { DatasetLifecycleKind, upsertFeatureSnapshot } from "../model/mlConsolePresentation";
import { UNKNOWN_ACCOUNT_ID } from "../../../components/scopedDrafts";
import { useTranslation } from "react-i18next";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import {
  archiveMlDatasetVersion,
  createInternalTelemetryDataset,
  deleteMlDatasetVersion,
  previewMlDatasetVersionLifecycle,
} from "../../../analytics/mlDatasetsApi";
import {
  archiveFeatureSnapshot,
  deleteFeatureSnapshot,
  generateFeatureSnapshot,
  previewFeatureSnapshotLifecycle,
} from "../../../analytics/mlFeatureSnapshotsApi";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { DatasetsTab } from "./MlDatasetsTab";
import { type MlFilteredPanelProps } from "../model/mlWorkspacePanel";

/** Connects the dataset tab to dataset and feature snapshot commands. */
export function MlDatasetsPanel({
  workspace,
  lifecycle,
  pipeline,
  statusFilter,
  onFilterChange,
}: MlFilteredPanelProps) {
  const { t } = useTranslation();
  return (
    <DatasetsTab
      refreshRecords={workspace.refreshMlWorkspace}
      isLifecyclePending={(kind, id, action) => lifecycle.isPending(`${kind}:${id}:${action}`)}
      datasetsAvailable={workspace.dataAvailable.datasets}
      datasets={workspace.datasetPageRecords}
      paging={{
        page: workspace.datasetPage,
        hasMore: workspace.datasetHasMore,
        loading: workspace.datasetLoading,
        selectPage: workspace.setDatasetPage,
      }}
      devices={workspace.devices}
      detail={workspace.datasetDetail}
      featureSnapshots={workspace.featureSnapshots}
      workflowMode={pipeline.context.family}
      accountId={workspace.effective?.accountId ?? UNKNOWN_ACCOUNT_ID}
      statusFilter={statusFilter}
      onFilterChange={async (value) => onFilterChange(value)}
      onCreateInternalDataset={async (body) => {
        workspace.setBusy(true);
        workspace.setError(null);
        try {
          const response = await createInternalTelemetryDataset(body);
          workspace.setMessage(
            t("pages.internalDatasetCreated", {
              value0: response.status,
              value1: response.acceptedRows,
              value2: response.rejectedRows,
            }),
          );
          pipeline.select({
            datasetVersionId: response.datasetVersionId,
            snapshotId: "",
            runId: "",
            modelId: "",
            policyId: "",
          });
          return response;
        } catch (e) {
          workspace.setError(safeMlError(e));
          throw e;
        } finally {
          workspace.setBusy(false);
        }
      }}
      isGeneratingSnapshot={lifecycle.isBlocked("snapshot:generate")}
      onGenerateFeatureSnapshot={async (body) => {
        await lifecycle.run("snapshot:generate", {
          label: t("features.generateFeatureSnapshot"),
          nonIdempotent: true,
          mutate: () => generateFeatureSnapshot(body),
          onCommitted: (snapshot) => {
            pipeline.select({
              datasetVersionId: body.datasetVersionId,
              snapshotId: snapshot.id,
              family:
                snapshot.modelFamily === MlModelFamily.FAILURE_PREDICTION
                  ? MlModelFamily.FAILURE_PREDICTION
                  : MlModelFamily.ANOMALY_DETECTION,
              horizonDays: snapshot.horizonDays,
              runId: "",
              modelId: "",
              policyId: "",
            });
            workspace.setFeatureSnapshots(
              upsertFeatureSnapshot(workspace.featureSnapshots, snapshot),
            );
            workspace.setMessage(t("pages.featureSnapshotGenerated"));
          },
          refresh: workspace.refreshMlWorkspace,
        });
      }}
      onLifecycle={async (kind, id, action, label) => {
        await lifecycle.execute(
          `${kind}:${id}:${action}`,
          id,
          action,
          label,
          () =>
            kind === DatasetLifecycleKind.DATASET
              ? previewMlDatasetVersionLifecycle(id, action)
              : previewFeatureSnapshotLifecycle(id, action),
          (reason) =>
            kind === DatasetLifecycleKind.DATASET
              ? action === MlLifecycleAction.ARCHIVE
                ? archiveMlDatasetVersion(id, reason)
                : deleteMlDatasetVersion(id, reason)
              : action === MlLifecycleAction.ARCHIVE
                ? archiveFeatureSnapshot(id, reason)
                : deleteFeatureSnapshot(id, reason),
          action === MlLifecycleAction.ARCHIVE
            ? t("pages.recordArchived", { value0: label })
            : t("pages.recordDeleted", { value0: label }),
          () => {
            if (kind === DatasetLifecycleKind.DATASET) workspace.setDatasetDetail(null);
            else
              workspace.setFeatureSnapshots((current) =>
                current.filter((snapshot) => snapshot.id !== id),
              );
          },
        );
      }}
      onSelect={async (datasetVersionId) => {
        if (datasetVersionId === pipeline.context.datasetVersionId)
          await workspace.loadDatasetDetail(datasetVersionId);
        else
          pipeline.select({
            datasetVersionId,
            snapshotId: "",
            runId: "",
            modelId: "",
            policyId: "",
          });
      }}
      onWorkflowModeChange={pipeline.setFamily}
    />
  );
}
