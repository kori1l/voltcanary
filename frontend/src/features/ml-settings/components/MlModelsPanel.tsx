import { useTranslation } from "react-i18next";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import { deleteMlModel, previewMlModelLifecycle } from "../../../analytics/mlModelsApi";
import { MlModelsTab } from "./MlModelsTab";
import { type MlFilteredPanelProps, refreshAfterCommand } from "../model/mlWorkspacePanel";

/** Connects the model tab to model registry commands. */
export function MlModelsPanel({
  workspace,
  lifecycle,
  pipeline,
  statusFilter,
  onFilterChange,
}: MlFilteredPanelProps) {
  const { t } = useTranslation();
  return (
    <MlModelsTab
      selectedModelId={pipeline.context.modelId}
      onClearSelection={() => pipeline.select({ modelId: "" })}
      onConfirmed={() => workspace.setMessage(t("pages.modelRegistryUpdated"))}
      isDeletePending={(id) => lifecycle.isPending(`model:${id}:delete`)}
      modelsAvailable={workspace.dataAvailable.models}
      models={workspace.models}
      statusFilter={statusFilter}
      onFilterChange={async (value) => onFilterChange(value)}
      onChanged={() => refreshAfterCommand(workspace)}
      onDelete={async (model) => {
        await lifecycle.execute(
          `model:${model.id}:delete`,
          model.id,
          MlLifecycleAction.DELETE,
          `${model.modelKey} v${model.version}`,
          () => previewMlModelLifecycle(model.id, MlLifecycleAction.DELETE),
          (reason) => deleteMlModel(model.id, reason),
          t("pages.modelDeleted"),
        );
      }}
      setError={workspace.setError}
    />
  );
}
