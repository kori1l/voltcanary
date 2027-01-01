import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { clearTokens, setSession } from "../../../api/client";
import { draftScope, saveScopedDraft } from "../../../components/scopedDrafts";
import { defaultDatasetWorkbenchDraft } from "../model/datasetWorkbench.utils";
import { DatasetWorkbench } from "./DatasetWorkbench";

beforeEach(() => {
  vi.spyOn(globalThis, "fetch").mockImplementation(async () => new Response("[]"));
  setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: "user" }))}.fixture`, "fixture");
});
afterEach(() => {
  clearTokens();
  localStorage.clear();
  vi.restoreAllMocks();
});

it("keeps the selected model family when a draft of another account is restored", async () => {
  const saved = {
    ...defaultDatasetWorkbenchDraft,
    name: "Saved dataset",
    modelFamily: MlModelFamily.ANOMALY_DETECTION,
  };
  saveScopedDraft(
    draftScope("second", "dataset-workbench", "new-dataset-v1")!,
    saved,
    Object.keys(saved),
  );
  const workbench = (accountId: string) => (
    <MemoryRouter>
      <DatasetWorkbench
        accountId={accountId}
        devices={[]}
        workflowMode={MlModelFamily.FAILURE_PREDICTION}
        onCreate={vi.fn()}
        onCreatedFromWorkbench={vi.fn()}
        onWorkflowModeChange={vi.fn()}
      />
    </MemoryRouter>
  );
  const view = render(workbench("first"));
  const family = screen.getByRole("combobox", { name: /Model family/ });
  expect(family).toHaveValue(MlModelFamily.FAILURE_PREDICTION);
  view.rerender(workbench("second"));
  expect(await screen.findByDisplayValue("Saved dataset")).toBeInTheDocument();
  expect(family).toHaveValue(MlModelFamily.FAILURE_PREDICTION);
});
