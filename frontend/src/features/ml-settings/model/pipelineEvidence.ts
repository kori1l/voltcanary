import {
  DatasetPipelineStepStatus,
  type DatasetPipelineStep,
} from "../../ml-datasets/model/datasetWorkbench.types";
import { ResourceStatus, type SectionResource } from "../../../components/useSectionResource";
import { isOneOf } from "../../../shared/valueMembership";
import { t } from "../../../i18n";

export function applyPipelineEvidence(
  steps: DatasetPipelineStep[],
  sections: { id: string; resource: SectionResource<unknown> }[],
): DatasetPipelineStep[] {
  return steps.map((step) => {
    const resource = sections.find((section) => section.id === step.id)?.resource;
    if (!resource || isOneOf(resource.status, [ResourceStatus.READY, ResourceStatus.EMPTY]))
      return step;
    if (resource.status === ResourceStatus.STALE)
      return {
        ...step,
        status: DatasetPipelineStepStatus.STALE,
        detail: t("features.retainedPrerequisiteEvidenceRefreshFailedRetryToVerifyReadiness"),
      };
    if (
      isOneOf(resource.status, [
        ResourceStatus.IDLE,
        ResourceStatus.WAITING_DEPENDENCY,
        ResourceStatus.LOADING,
      ])
    )
      return {
        ...step,
        status: DatasetPipelineStepStatus.LOADING,
        detail: t("features.waitingToVerifyPrerequisiteEvidence"),
      };
    return {
      ...step,
      status: DatasetPipelineStepStatus.UNAVAILABLE,
      detail: t("features.unableToVerifyPrerequisiteRetryItsInventoryAbsenceHas"),
    };
  });
}
