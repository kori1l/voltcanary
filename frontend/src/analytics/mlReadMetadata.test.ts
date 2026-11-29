import { beforeEach, expect, it, vi } from "vitest";
import { apiRequest } from "../api/client";
import { listMlModels, approveMlModel } from "./mlModuleApi";
vi.mock("../api/client", () => ({ apiRequest: vi.fn() }));
beforeEach(() => vi.clearAllMocks());
it("retains typed server metadata and lineage in inventory and commands", async () => {
  const model = {
    id: "model",
    trainingRunId: "run",
    compatibleDeviceTypes: ["FRIDGE"],
    supportedMetrics: ["power"],
    evaluationMetrics: { approvalGates: { promotionEligible: false } },
  };
  vi.mocked(apiRequest).mockResolvedValueOnce([model]).mockResolvedValueOnce(model);
  expect(await listMlModels()).toEqual([model]);
  expect(await approveMlModel("model", "Reviewed")).toEqual(model);
});
it("rejects an unavailable model inventory", async () => {
  vi.mocked(apiRequest).mockResolvedValue(null);
  await expect(listMlModels()).rejects.toThrow("invalid list response");
});
