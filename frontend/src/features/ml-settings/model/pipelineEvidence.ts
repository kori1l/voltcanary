import { t } from "../../../i18n";
import type { DatasetPipelineStep } from "../../ml-datasets/model/datasetWorkbench.types";
import type { SectionResource } from "../../../components/useSectionResource";

export function applyPipelineEvidence(
  steps: DatasetPipelineStep[],
  sections: { id: string; resource: SectionResource<unknown> }[],
): DatasetPipelineStep[] {
  return steps.map((step) => {
    const resource = sections.find((section) => section.id === step.id)?.resource;
    if (!resource || ["ready", "empty"].includes(resource.status)) return step;
    if (resource.status === "stale")
      return {
        ...step,
        status: "stale",
        detail: t("features.retainedPrerequisiteEvidenceRefreshFailedRetryToVerifyReadiness"),
      };
    if (["idle", "waiting-dependency", "loading"].includes(resource.status))
      return {
        ...step,
        status: "loading",
        detail: t("features.waitingToVerifyPrerequisiteEvidence"),
      };
    return {
      ...step,
      status: "unavailable",
      detail: t("features.unableToVerifyPrerequisiteRetryItsInventoryAbsenceHas"),
    };
  });
}
