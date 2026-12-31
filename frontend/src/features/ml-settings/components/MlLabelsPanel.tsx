import { useTranslation } from "react-i18next";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import { deleteMlLabel, previewMlLabelLifecycle } from "../../../analytics/mlLabelsApi";
import { LabelsTab } from "./MlLabelsTab";
import { type MlPanelProps } from "../model/mlWorkspacePanel";

/** Connects the label tab to label commands of the selected dataset. */
export function MlLabelsPanel({ workspace, lifecycle, pipeline }: MlPanelProps) {
  const { t } = useTranslation();
  return (
    <LabelsTab
      onConfirmed={() => workspace.setMessage(t("pages.labelReviewUpdated"))}
      selectedDatasetVersionId={pipeline.context.datasetVersionId}
      selectedHorizonDays={pipeline.context.horizonDays}
      onSelectionChange={(datasetVersionId) =>
        pipeline.select({
          datasetVersionId,
          snapshotId: "",
          runId: "",
          modelId: "",
          policyId: "",
        })
      }
      onHorizonChange={(horizonDays) => pipeline.select({ horizonDays })}
      devices={workspace.devices}
      audit={workspace.labelAudit}
      datasets={workspace.datasets}
      labels={workspace.labels}
      onAudit={workspace.loadLabelAudit}
      onChanged={async (datasetVersionId) => {
        if ((await workspace.refreshLabels(datasetVersionId)) === null)
          throw new Error(t("pages.labelRecordsUnavailableRetryThisRead"));
      }}
      isDeletePending={(id) => lifecycle.isPending(`label:${id}:delete`)}
      onDelete={async (label) => {
        await lifecycle.execute(
          `label:${label.id}:delete`,
          label.id,
          MlLifecycleAction.DELETE,
          t("pages.labelRecord", { value0: label.label }),
          () => previewMlLabelLifecycle(label.id, MlLifecycleAction.DELETE),
          (reason) => deleteMlLabel(label.id, reason),
          t("pages.labelDeleted"),
          () => workspace.setLabels(workspace.labels.filter((item) => item.id !== label.id)),
          () => workspace.refreshLabels(label.datasetVersionId),
        );
      }}
      setError={workspace.setError}
    />
  );
}
