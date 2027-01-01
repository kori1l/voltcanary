import {
  AlertRuleConditionType,
  AlertRuleScopeType,
  AlertRuleType,
  AlertSeverity,
  alertRuleEditorPolicy,
} from "../../alerts/alertRuleContract";
import type { AlertRule, AlertRuleRequest } from "../../alerts/alertRulesApi";
import { t } from "../../i18n";
import { getMetricDefinition } from "../telemetry/model/telemetry.utils";

const thresholdConditions = new Set<AlertRuleConditionType>([
  AlertRuleConditionType.ABOVE_THRESHOLD,
  AlertRuleConditionType.BELOW_THRESHOLD,
]);
const pointCountConditions = new Set<AlertRuleConditionType>([
  AlertRuleConditionType.GROWTH_RATE,
  AlertRuleConditionType.LONG_HIGH_RUN,
]);
const resourceScopes = new Set<AlertRuleScopeType>([
  AlertRuleScopeType.LOCATION,
  AlertRuleScopeType.DEVICE,
]);

/** The saved rule, or the proposed values of a new one. */
export function initialAlertRuleDraft(
  existing: AlertRule | undefined,
  { metric, deviceId }: { metric: string; deviceId?: string | null },
): AlertRuleRequest {
  return existing
    ? {
        name: existing.name,
        description: existing.description,
        ruleType: existing.ruleType,
        enabled: existing.enabled,
        scopeType: existing.scopeType,
        scopeId: existing.scopeId,
        deviceType: existing.deviceType,
        metric: existing.metric,
        conditionType: existing.conditionType,
        threshold: existing.threshold,
        thresholdUnit: existing.thresholdUnit,
        baselineMultiplier: existing.baselineMultiplier,
        minPoints: existing.minPoints,
        severity: existing.severity,
        cooldownSeconds: existing.cooldownSeconds,
        deduplicationWindowSeconds: existing.deduplicationWindowSeconds,
        notificationChannelIds: existing.notificationChannelIds,
        config: existing.config,
      }
    : {
        name: t("features.powerSpikeRule"),
        ruleType: AlertRuleType.POWER_SPIKE,
        enabled: true,
        scopeType: deviceId ? AlertRuleScopeType.DEVICE : AlertRuleScopeType.FLEET,
        scopeId: deviceId || null,
        metric,
        conditionType: AlertRuleConditionType.BASELINE_MULTIPLIER,
        threshold: null,
        baselineMultiplier: alertRuleEditorPolicy.baselineMultiplier,
        severity: AlertSeverity.WARNING,
        cooldownSeconds: alertRuleEditorPolicy.cooldownSeconds,
        deduplicationWindowSeconds: alertRuleEditorPolicy.deduplicationWindowSeconds,
        notificationChannelIds: [],
        config: {},
      };
}

/** Values that the condition of the rule needs. */
export function ruleRequirements(draft: AlertRuleRequest) {
  return {
    thresholdRequired: thresholdConditions.has(draft.conditionType),
    multiplierRequired: draft.conditionType === AlertRuleConditionType.BASELINE_MULTIPLIER,
    pointsRequired: pointCountConditions.has(draft.conditionType),
  };
}

export function isAlertRuleDraftValid(draft: AlertRuleRequest) {
  const { thresholdRequired, multiplierRequired, pointsRequired } = ruleRequirements(draft);
  return Boolean(
    draft.name.trim() &&
    draft.metric &&
    (!thresholdRequired ||
      (draft.threshold !== null &&
        draft.threshold !== undefined &&
        Number.isFinite(draft.threshold))) &&
    (!multiplierRequired || (draft.baselineMultiplier && draft.baselineMultiplier > 0)) &&
    (!pointsRequired || (draft.minPoints && draft.minPoints >= 1)) &&
    (!resourceScopes.has(draft.scopeType) || draft.scopeId) &&
    (draft.scopeType !== AlertRuleScopeType.DEVICE_TYPE || draft.deviceType),
  );
}

/** The request body without the values that the condition does not use. */
export function alertRulePayload(draft: AlertRuleRequest): AlertRuleRequest {
  const { thresholdRequired, multiplierRequired, pointsRequired } = ruleRequirements(draft);
  return {
    ...draft,
    name: draft.name.trim(),
    threshold: thresholdRequired ? draft.threshold : null,
    thresholdUnit: thresholdRequired
      ? getMetricDefinition(draft.metric).unit || draft.thresholdUnit
      : null,
    baselineMultiplier: multiplierRequired ? draft.baselineMultiplier : null,
    minPoints: pointsRequired ? draft.minPoints : null,
  };
}
