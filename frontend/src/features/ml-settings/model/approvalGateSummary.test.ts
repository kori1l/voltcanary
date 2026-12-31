import { expect, it } from "vitest";
import type { MlModelVersion } from "../../../analytics/mlModelContract";
import { approvalGateSummary } from "./approvalGateSummary";

const model = (evaluationMetrics: Record<string, unknown>) =>
  ({ evaluationMetrics }) as MlModelVersion;
const gate = {
  status: "PASSED",
  profileId: "failure",
  profileVersion: "1",
  thresholdSource: "server",
  promotionEligible: true,
  criteria: [{ name: "artifact_load_test", passed: true, observed: 1, threshold: 1 }],
};

it("does not infer server approval from legacy metrics and artifact presence", () => {
  expect(
    approvalGateSummary(
      model({
        failurePositiveLabels: 100,
        labelCoverage: 1,
        failureValidationSamples: 100,
        failureFalseAlertsPerDeviceMonth: 0,
      }),
    ),
  ).toMatchObject({ status: "UNAVAILABLE", promotionEligible: false });
});

it("requires a complete server profile and boolean criterion outcomes", () => {
  for (const invalid of [
    { ...gate, profileVersion: null },
    { ...gate, criteria: [] },
    { ...gate, criteria: [{ name: "artifact_load_test", passed: "false" }] },
    { ...gate, promotionEligible: undefined },
  ]) {
    expect(approvalGateSummary(model({ approvalGates: invalid })).promotionEligible).toBe(false);
  }
});

it("renders server eligibility only when every criterion passed", () => {
  expect(approvalGateSummary(model({ approvalGates: gate })).promotionEligible).toBe(true);
  expect(
    approvalGateSummary(
      model({
        approvalGates: { ...gate, criteria: [{ name: "artifact_load_test", passed: false }] },
      }),
    ).promotionEligible,
  ).toBe(false);
});
