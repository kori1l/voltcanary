import { z } from "zod";

export const AlertRuleType = {
  POWER_SPIKE: "POWER_SPIKE",
  CONSUMPTION_GROWTH: "CONSUMPTION_GROWTH",
  LONG_CYCLE: "LONG_CYCLE",
  OFFLINE: "OFFLINE",
  THRESHOLD: "THRESHOLD",
  CUSTOM: "CUSTOM",
} as const;
export type AlertRuleType = (typeof AlertRuleType)[keyof typeof AlertRuleType];
export const AlertRuleScopeType = {
  FLEET: "FLEET",
  LOCATION: "LOCATION",
  DEVICE_TYPE: "DEVICE_TYPE",
  DEVICE: "DEVICE",
} as const;
export type AlertRuleScopeType = (typeof AlertRuleScopeType)[keyof typeof AlertRuleScopeType];
export const AlertRuleConditionType = {
  BASELINE_MULTIPLIER: "BASELINE_MULTIPLIER",
  ABOVE_THRESHOLD: "ABOVE_THRESHOLD",
  BELOW_THRESHOLD: "BELOW_THRESHOLD",
  GROWTH_RATE: "GROWTH_RATE",
  LONG_HIGH_RUN: "LONG_HIGH_RUN",
  MISSING_TELEMETRY: "MISSING_TELEMETRY",
} as const;
export type AlertRuleConditionType =
  (typeof AlertRuleConditionType)[keyof typeof AlertRuleConditionType];
export const AlertSeverity = {
  INFO: "INFO",
  WARNING: "WARNING",
  HIGH: "HIGH",
  CRITICAL: "CRITICAL",
} as const;
export type AlertSeverity = (typeof AlertSeverity)[keyof typeof AlertSeverity];
export const RuleEvaluationStatus = {
  EVALUATED: "EVALUATED",
  NO_DATA: "NO_DATA",
  NOT_SUPPORTED: "NOT_SUPPORTED",
  INSUFFICIENT_DATA: "INSUFFICIENT_DATA",
  VALID_NOT_EVALUATED: "VALID_NOT_EVALUATED",
} as const;
export type RuleEvaluationStatus = (typeof RuleEvaluationStatus)[keyof typeof RuleEvaluationStatus];
export const alertRuleTypeSchema = z.enum(AlertRuleType);
export const alertRuleScopeSchema = z.enum(AlertRuleScopeType);
export const alertRuleConditionSchema = z.enum(AlertRuleConditionType);
export const alertSeveritySchema = z.enum(AlertSeverity);
export const alertRuleStateSchema = z.object({
  ruleType: alertRuleTypeSchema,
  scopeType: alertRuleScopeSchema,
  conditionType: alertRuleConditionSchema,
  severity: alertSeveritySchema,
});
export const alertRuleRequestSchema = alertRuleStateSchema.extend({
  name: z.string(),
  description: z.string().nullable().optional(),
  enabled: z.boolean().optional(),
  scopeId: z.string().nullable().optional(),
  deviceType: z.string().nullable().optional(),
  metric: z.string(),
  threshold: z.number().finite().nullable().optional(),
  thresholdUnit: z.string().nullable().optional(),
  baselineMultiplier: z.number().finite().nullable().optional(),
  minPoints: z.number().finite().nullable().optional(),
  cooldownSeconds: z.number().finite().optional(),
  deduplicationWindowSeconds: z.number().finite().optional(),
  notificationChannelIds: z.array(z.string()).optional(),
  config: z.record(z.string(), z.unknown()).optional(),
});
export const alertRuleDraftSchema = alertRuleRequestSchema.omit({ config: true }).partial();
export const ruleEvaluationStateSchema = z.object({
  severity: alertSeveritySchema,
  evaluationStatus: z.enum(RuleEvaluationStatus),
});
export const alertRuleEditorPolicy = {
  baselineMultiplier: 1.8,
  cooldownSeconds: 900,
  deduplicationWindowSeconds: 900,
  defaultPreviewRangeMs: 86_400_000,
  millisecondsPerMinute: 60_000,
  localDateTimeLength: 19,
} as const;
