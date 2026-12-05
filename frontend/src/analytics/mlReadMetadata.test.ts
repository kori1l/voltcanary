import { beforeEach, expect, it, vi } from "vitest";
import { apiRequest } from "../api/client";
import { listMlModels, approveMlModel } from "./mlModuleApi";
import { mlModelFixture } from "../test/fixtures/mlModel";
vi.mock("../api/client", () => ({ apiRequest: vi.fn() }));
beforeEach(() => vi.clearAllMocks());
it("retains typed server metadata and lineage in inventory and commands", async () => {
  const model = mlModelFixture({
    evaluationMetrics: { approvalGates: { promotionEligible: false } },
  });
  vi.mocked(apiRequest).mockResolvedValueOnce([model]).mockResolvedValueOnce(model);
  expect(await listMlModels()).toEqual([model]);
  expect(await approveMlModel(model.id, "Reviewed")).toEqual(model);
});
it("rejects an unavailable model inventory", async () => {
  vi.mocked(apiRequest).mockResolvedValue(null);
  await expect(listMlModels()).rejects.toThrow("invalid list response");
});
