import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { apiRequest } from "../api/client";
import i18n from "../i18n";
import { TestLanguage } from "../test/languages";
import en from "../i18n/locales/en.json";
import ru from "../i18n/locales/ru.json";
import { getLatestPrediction, type PredictionResponse } from "./analyticsApi";
import { resolveDeploymentPolicy } from "./mlDeploymentPoliciesApi";
import { MlDeploymentMode, MlPolicyFallbackReason } from "./mlDeploymentContract";
import {
  PredictionFallbackReason,
  PredictionPath,
  PredictionStatus,
  PredictionModelType,
  RiskDriverDirection,
  FailureRiskBand,
  hasInferenceEvidence,
} from "./predictionContract";
import {
  predictionFallbackLabel,
  predictionPathLabel,
  predictionStatusLabel,
  predictionModelTypeLabel,
  riskDriverDirectionLabel,
  failureRiskBandLabel,
} from "../features/ml-settings/model/predictionPresentation";

vi.mock("../api/client", () => ({ apiRequest: vi.fn() }));
beforeEach(() => vi.clearAllMocks());
afterEach(async () => {
  await i18n.changeLanguage(TestLanguage.English);
});

const deviceId = "00000000-0000-0000-0000-000000000001";
const prediction = {
  deviceId,
  modelVersionId: "",
  modelFamily: "",
  modelName: "ml-unavailable",
  modelVersion: "unknown",
  modelType: "",
  modelStatus: "",
  predictionStatus: "UNAVAILABLE",
  policySource: "",
  deploymentMode: MlDeploymentMode.DISABLED,
  resolvedDeviceType: "FRIDGE",
  canaryPercent: null,
  canaryIncluded: false,
  predictionPath: PredictionPath.FALLBACK,
  fallbackReason: PredictionFallbackReason.ML_UNAVAILABLE_OR_BASELINE_FALLBACK,
  shadowPrediction: false,
  anomalyScore: 0,
  degradationScore: 0,
  failureRiskScore: null,
  failureHorizonDays: null,
  failureRiskBand: null,
  confidence: 0,
  inputHash: "input-hash",
  riskDrivers: [],
  labelCoverage: null,
  trainingDataWindow: {},
  signals: [],
  explanations: [],
  recommendedActions: [],
  createdAt: "2026-12-05T00:00:00Z",
} satisfies PredictionResponse;

it.each([
  { fallbackReason: "UNKNOWN" },
  { fallbackReason: "NONE" },
  { predictionStatus: "MODEL" },
  { predictionStatus: "TRAINED_MODLE" },
  { modelType: "gradient_boosted_tree" },
  { modelType: "NONE" },
  { predictionPath: "MODEL_SELECTED" },
  { predictionStatus: 1 },
  { failureRiskBand: "URGENT" },
  { failureRiskBand: 1 },
  {
    riskDrivers: [
      { feature: "power", value: 1, weight: 1, contribution: 1, direction: "increases" },
    ],
  },
  { riskDrivers: [{ feature: "power", direction: "model_importance" }] },
  { deviceId: "00000000-0000-0000-0000-000000000099" },
])(
  "rejects unsupported decision metadata or another device at the actual prediction API %j",
  async (patch) => {
    vi.mocked(apiRequest).mockResolvedValue({ ...prediction, ...patch });
    await expect(getLatestPrediction(deviceId)).rejects.toThrow("invalid response");
  },
);

it("retains the empty no-fallback wire rather than inventing a NONE code", async () => {
  const active = {
    ...prediction,
    predictionPath: PredictionPath.ACTIVE,
    fallbackReason: PredictionFallbackReason.NONE,
  };
  vi.mocked(apiRequest).mockResolvedValue(active);
  expect(await getLatestPrediction(deviceId)).toEqual(active);
});

it("retains explicit negative-zero direction and forest importance through the actual API", async () => {
  const drivers = [
    {
      feature: "power",
      value: 12,
      weight: -0.5,
      contribution: -0,
      direction: RiskDriverDirection.DECREASES_RISK,
    },
    {
      feature: "temperature",
      value: 2,
      weight: 0.4,
      contribution: 0.4,
      direction: RiskDriverDirection.MODEL_IMPORTANCE,
    },
  ];
  vi.mocked(apiRequest).mockResolvedValue({
    ...prediction,
    failureRiskBand: FailureRiskBand.MEDIUM,
    riskDrivers: drivers,
  });
  const result = await getLatestPrediction(deviceId);
  expect(result.riskDrivers).toEqual(drivers);
  expect(result.failureRiskBand).toBe("MEDIUM");
});

it("uses confidence only for recorded inference evidence, including feature failures without string heuristics", () => {
  expect(hasInferenceEvidence(PredictionStatus.TRAINED_MODEL)).toBe(true);
  expect(hasInferenceEvidence(PredictionStatus.BASELINE_HEURISTIC)).toBe(true);
  expect(hasInferenceEvidence(PredictionStatus.FEATURE_SCHEMA_MISMATCH)).toBe(false);
  expect(hasInferenceEvidence(PredictionStatus.FEATURES_UNAVAILABLE)).toBe(false);
  expect(hasInferenceEvidence(PredictionStatus.MODEL_INCOMPATIBLE)).toBe(false);
});

it("keeps policy resolution reasons narrower than prediction fallback reasons", async () => {
  const policy = {
    policySource: null,
    policyId: null,
    modelVersionId: null,
    mode: MlDeploymentMode.DISABLED,
    resolvedDeviceType: "FRIDGE",
    canaryPercent: null,
    canaryIncluded: null,
    fallbackEnabled: true,
    fallbackReason: MlPolicyFallbackReason.BASELINE_HEURISTIC_FALLBACK,
  };
  vi.mocked(apiRequest)
    .mockResolvedValueOnce(policy)
    .mockResolvedValueOnce({ ...policy, fallbackReason: PredictionFallbackReason.ML_DISABLED });
  expect(await resolveDeploymentPolicy(deviceId, "FRIDGE")).toEqual(policy);
  await expect(resolveDeploymentPolicy(deviceId, "FRIDGE")).rejects.toThrow("invalid response");
});

it("translates stable decision codes at render time in both languages", async () => {
  for (const [language, messages] of [
    [TestLanguage.English, en],
    [TestLanguage.Russian, ru],
  ] as const) {
    await i18n.changeLanguage(language);
    expect(predictionFallbackLabel(PredictionFallbackReason.MAINTENANCE_SUPPRESSED)).toBe(
      messages["features.predictionFallbackMAINTENANCE_SUPPRESSED"],
    );
    expect(predictionPathLabel(PredictionPath.FALLBACK)).toBe(
      messages["features.predictionPathFALLBACK"],
    );
    expect(predictionStatusLabel(PredictionStatus.TRAINED_MODEL)).toBe(
      messages["features.predictionStatusTRAINED_MODEL"],
    );
    expect(predictionModelTypeLabel(PredictionModelType.TRAINED_FAILURE_PREDICTION)).toBe(
      messages["features.runtimeTypeFailure"],
    );
    expect(riskDriverDirectionLabel(RiskDriverDirection.MODEL_IMPORTANCE)).toBe(
      messages["features.globalFeatureImportance"],
    );
    expect(failureRiskBandLabel(FailureRiskBand.CRITICAL)).toBe(
      messages["features.failureBandCritical"],
    );
    vi.mocked(apiRequest).mockResolvedValue({ ...prediction, fallbackReason: "UNKNOWN" });
    await expect(getLatestPrediction(deviceId)).rejects.toThrow(
      messages["analytics.predictionMetadataInvalidResponse"],
    );
  }
});
