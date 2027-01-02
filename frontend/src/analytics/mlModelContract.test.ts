import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { apiRequest } from "../api/client";
import i18n from "../i18n";
import { TestLanguage } from "../test/languages";
import { mlModelFixture } from "../test/fixtures/mlModel";
import { modelOriginLabel } from "../features/ml-settings/model/mlConsolePresentation";
import { listMlModels, approveMlModel } from "./mlModelsApi";
import { MlModelOrigin } from "./mlModelContract";
import en from "../i18n/locales/en.json";
import ru from "../i18n/locales/ru.json";

vi.mock("../api/client", () => ({ apiRequest: vi.fn() }));
beforeEach(() => vi.clearAllMocks());
afterEach(async () => {
  await i18n.changeLanguage(TestLanguage.English);
});

it.each([
  { modelOrigin: "UNKNOWN" },
  { family: "UNKNOWN" },
  { status: "RUNNING" },
  { demoModel: true },
  { systemHeuristic: true },
  { supportedMetrics: "power" },
  { evaluationMetrics: null },
])("rejects malformed inventory metadata %j at the actual API", async (patch) => {
  vi.mocked(apiRequest).mockResolvedValue([{ ...mlModelFixture(), ...patch }]);
  await expect(listMlModels()).rejects.toThrow("invalid response");
});

it("preserves system account null and demo precedence when both provenance flags are true", async () => {
  const model = mlModelFixture({
    accountId: null,
    modelOrigin: MlModelOrigin.DEMO,
    demoModel: true,
    systemHeuristic: true,
  });
  vi.mocked(apiRequest).mockResolvedValue([model]);
  expect(await listMlModels()).toEqual([model]);
});

it("rejects a lifecycle response for a different model", async () => {
  const model = mlModelFixture();
  vi.mocked(apiRequest).mockResolvedValue({ ...model, id: "00000000-0000-0000-0000-000000000099" });
  await expect(approveMlModel(model.id, "Reviewed")).rejects.toThrow("invalid response");
});

it("localizes provenance and malformed metadata errors in both languages", async () => {
  for (const [language, messages] of [
    [TestLanguage.English, en],
    [TestLanguage.Russian, ru],
  ] as const) {
    await i18n.changeLanguage(language);
    expect(
      modelOriginLabel(mlModelFixture({ modelOrigin: MlModelOrigin.DEMO, demoModel: true })),
    ).toBe(messages["features.modelOriginDemo"]);
    expect(modelOriginLabel(mlModelFixture())).toBe(messages["features.modelOriginTrained"]);
    vi.mocked(apiRequest).mockResolvedValue([{ ...mlModelFixture(), modelOrigin: "UNKNOWN" }]);
    await expect(listMlModels()).rejects.toThrow(
      messages["analytics.modelMetadataInvalidResponse"],
    );
  }
});
