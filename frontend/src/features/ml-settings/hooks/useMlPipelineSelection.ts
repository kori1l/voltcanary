import type { useConsoleQuery } from "../../../app/useConsoleQuery";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { WorkflowMode } from "../model/mlConsolePresentation";
import { initialPipelineContext, type PipelineContext } from "../model/pipelineContext";

const pipelineAddressKeys = [
  "datasetVersionId",
  "snapshotId",
  "runId",
  "modelId",
  "policyId",
  "family",
  "horizonDays",
] as const;

/** The pipeline records selected in the page address. */
export function useMlPipelineSelection(query: ReturnType<typeof useConsoleQuery>) {
  const [family, setFamily] = query.state<WorkflowMode>("family", MlModelFamily.ANOMALY_DETECTION);
  const context: PipelineContext = {
    ...initialPipelineContext(),
    datasetVersionId: query.params.get("datasetVersionId") ?? "",
    snapshotId: query.params.get("snapshotId") ?? "",
    runId: query.params.get("runId") ?? "",
    modelId: query.params.get("modelId") ?? "",
    policyId: query.params.get("policyId") ?? "",
    family,
    horizonDays: query.params.has("horizonDays") ? Number(query.params.get("horizonDays")) : null,
  };

  function select(value: Partial<PipelineContext>, replace = false) {
    const patch: Record<string, string | number | null> = {};
    for (const key of pipelineAddressKeys) if (key in value) patch[key] = value[key] ?? null;
    query.update(patch, replace);
  }
  return { context, family, setFamily, select };
}
