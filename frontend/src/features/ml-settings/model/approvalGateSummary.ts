import { ApprovalGateStatus } from "../../../analytics/approvalGateContract";
import type { MlModelVersion } from "../../../analytics/mlModelContract";
import { t } from "../../../i18n";
import {
  metricNumber,
  formatPercentMetric,
  formatDecimalMetric,
  stringMetric,
} from "./metricPresentation";

export type ApprovalGateCriterion = {
  name: string;
  observed: number | null;
  threshold: number | null;
  passed: boolean;
  reason: string;
};

export type ApprovalGateSummary = {
  status: string;
  profileId: string | null;
  profileVersion: string | null;
  thresholdSource: string | null;
  promotionEligible: boolean;
  criteria: ApprovalGateCriterion[];
  failedCriteria: ApprovalGateCriterion[];
};

export function approvalGateSummary(model: MlModelVersion): ApprovalGateSummary {
  return (
    explicitApprovalGateSummary(model.evaluationMetrics ?? {}) ?? {
      status: ApprovalGateStatus.UNAVAILABLE,
      profileId: null,
      profileVersion: null,
      thresholdSource: null,
      promotionEligible: false,
      criteria: [],
      failedCriteria: [],
    }
  );
}

export function explicitApprovalGateSummary(
  metrics: Record<string, unknown>,
): ApprovalGateSummary | null {
  const raw = metrics.approvalGates;
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const gates = raw as Record<string, unknown>;
  const profileId = stringMetric(gates, "profileId");
  const profileVersion = stringMetric(gates, "profileVersion");
  const thresholdSource = stringMetric(gates, "thresholdSource");
  const status = stringMetric(gates, "status");
  if (
    !profileId?.trim() ||
    !profileVersion?.trim() ||
    !thresholdSource?.trim() ||
    !status ||
    typeof gates.promotionEligible !== "boolean" ||
    !Array.isArray(gates.criteria) ||
    gates.criteria.length === 0
  )
    return null;
  const criteria: ApprovalGateCriterion[] = [];
  for (const rawCriterion of gates.criteria) {
    if (!rawCriterion || typeof rawCriterion !== "object" || Array.isArray(rawCriterion))
      return null;
    const item = rawCriterion as Record<string, unknown>;
    const name = stringMetric(item, "name");
    if (!name?.trim() || typeof item.passed !== "boolean") return null;
    criteria.push({
      name,
      observed: metricNumber(item, "observed"),
      threshold: metricNumber(item, "threshold"),
      passed: item.passed,
      reason: stringMetric(item, "reason") ?? t("features.approvalGateFailed"),
    });
  }
  const failedCriteria = criteria.filter((item) => !item.passed);
  return {
    status,
    profileId,
    profileVersion,
    thresholdSource,
    criteria,
    failedCriteria,
    promotionEligible:
      gates.promotionEligible &&
      status === ApprovalGateStatus.PASSED &&
      failedCriteria.length === 0,
  };
}

export function formatGateValue(gate: ApprovalGateCriterion) {
  if (gate.observed === null) {
    return "N/A";
  }
  if (
    gate.name.includes("coverage") ||
    gate.name.includes("precision") ||
    gate.name.includes("recall")
  ) {
    return formatPercentMetric(gate.observed);
  }
  return formatGateNumber(gate.observed);
}

export function formatGateThreshold(gate: ApprovalGateCriterion) {
  if (gate.threshold === null) {
    return "N/A";
  }
  if (
    gate.name.includes("coverage") ||
    gate.name.includes("precision") ||
    gate.name.includes("recall")
  ) {
    return formatPercentMetric(gate.threshold);
  }
  return formatGateNumber(gate.threshold);
}

export function formatGateNumber(value: number) {
  return Number.isInteger(value) ? String(value) : formatDecimalMetric(value);
}
