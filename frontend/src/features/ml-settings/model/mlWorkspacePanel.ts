import type { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { t } from "../../../i18n";
import type { useMlLifecycleCommands } from "../hooks/useMlLifecycleCommands";
import type { useMlPipeline } from "../hooks/useMlPipeline";
import type { useMlWorkspaceData } from "../hooks/useMlWorkspaceData";

type MlWorkspace = ReturnType<typeof useMlWorkspaceData>;

export interface MlPanelProps {
  workspace: MlWorkspace;
  lifecycle: ReturnType<typeof useMlLifecycleCommands>;
  pipeline: ReturnType<typeof useMlPipeline>;
}
export interface MlFilteredPanelProps extends MlPanelProps {
  statusFilter: MlLifecycleStatusFilter;
  onFilterChange: (value: MlLifecycleStatusFilter) => void;
}

/** Loads the records again after a saved command; a failure tells that only the reads failed. */
export async function refreshAfterCommand(workspace: MlWorkspace) {
  if (!(await workspace.refreshMlWorkspace()))
    throw new Error(t("pages.savedCommandWorkspaceReadsAreUnavailable"));
}
