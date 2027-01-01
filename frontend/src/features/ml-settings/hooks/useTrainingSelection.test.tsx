import { renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, it } from "vitest";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { clearTokens, setSession } from "../../../api/client";
import { draftScope, saveScopedDraft } from "../../../components/scopedDrafts";
import { initialPipelineContext } from "../model/pipelineContext";
import { useTrainingSelection } from "./useTrainingSelection";

beforeEach(() =>
  setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: "user" }))}.fixture`, "fixture"),
);
afterEach(() => {
  clearTokens();
  localStorage.clear();
});

it("keeps the selected pipeline when a draft of another account is restored", () => {
  const pipeline = {
    ...initialPipelineContext(),
    datasetVersionId: "dataset",
    snapshotId: "selected-snapshot",
    family: MlModelFamily.FAILURE_PREDICTION,
    horizonDays: 30,
  };
  const saved = {
    datasetVersionId: "dataset",
    featureSnapshotId: "outdated-snapshot",
    modelFamily: MlModelFamily.ANOMALY_DETECTION,
    algorithm: "chosen-algorithm",
    failureHorizonDays: 7,
    minimumPositiveLabels: 40,
    minimumLabelCoverage: 0.9,
  };
  saveScopedDraft(
    draftScope("second", "training.dataset", "new-run-v1")!,
    saved,
    Object.keys(saved),
  );
  const { result, rerender } = renderHook(
    ({ accountId }) =>
      useTrainingSelection({ accountId, datasets: [], featureSnapshots: [], pipeline }),
    { initialProps: { accountId: "first" } },
  );
  rerender({ accountId: "second" });
  expect(result.current.draft).toEqual({
    ...saved,
    // An unavailable snapshot is cleared, the outdated one must not come back.
    featureSnapshotId: "",
    modelFamily: MlModelFamily.FAILURE_PREDICTION,
    failureHorizonDays: 30,
  });
});
