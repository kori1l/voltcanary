import { codeLabel } from "../../../shared/codeLabel";
import { useTranslation } from "react-i18next";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import {
  archiveTrainingRun,
  deleteTrainingRun,
  previewTrainingRunLifecycle,
} from "../../../analytics/mlTrainingApi";
import { TrainingTab } from "./MlTrainingTab";
import { type MlFilteredPanelProps, refreshAfterCommand } from "../model/mlWorkspacePanel";

/** Connects the training tab to training run commands. */
export function MlTrainingPanel({
  workspace,
  lifecycle,
  pipeline,
  statusFilter,
  onFilterChange,
}: MlFilteredPanelProps) {
  const { t } = useTranslation();
  // The draft is stored per account, so the form waits until the account is known.
  if (!workspace.effective?.accountId)
    return <p role="status">{t("pages.loadingAccountContextBeforeEditingTheTrainingDraft")}</p>;
  return (
    <TrainingTab
      onConfirmed={() => workspace.setMessage(t("pages.trainingWorkflowUpdated"))}
      isLifecyclePending={(id, action) => lifecycle.isPending(`run:${id}:${action}`)}
      pipelineContext={pipeline.context}
      onPipelineChange={pipeline.select}
      runsAvailable={workspace.dataAvailable.trainingRuns}
      datasets={workspace.datasets}
      accountId={workspace.effective.accountId}
      featureSnapshots={workspace.featureSnapshots}
      runs={workspace.trainingPageRuns}
      page={workspace.trainingPage}
      hasMore={workspace.trainingHasMore}
      loading={workspace.trainingLoading}
      onPageChange={workspace.setTrainingPage}
      statusFilter={statusFilter}
      onFilterChange={async (value) => onFilterChange(value)}
      onChanged={() => refreshAfterCommand(workspace)}
      onLifecycle={async (run, action) => {
        await lifecycle.execute(
          `run:${run.id}:${action}`,
          run.id,
          action,
          t("pages.trainingRunRecord", { value0: codeLabel(run.modelFamily) }),
          () => previewTrainingRunLifecycle(run.id, action),
          (reason) =>
            action === MlLifecycleAction.ARCHIVE
              ? archiveTrainingRun(run.id, reason)
              : deleteTrainingRun(run.id, reason),
          action === MlLifecycleAction.ARCHIVE
            ? t("pages.trainingRunArchived")
            : t("pages.trainingRunDeleted"),
        );
      }}
      setError={workspace.setError}
    />
  );
}
