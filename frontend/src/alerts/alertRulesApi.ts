import { filterQuery } from "../api/filterQuery";
import { apiRequest } from "../api/client";
import { z } from "zod";
import {
  AlertRuleType,
  AlertRuleScopeType,
  AlertRuleConditionType,
  AlertSeverity,
  RuleEvaluationStatus,
  alertRuleStateSchema,
  alertRuleRequestSchema,
  ruleEvaluationStateSchema,
} from "./alertRuleContract";

export interface AlertRule {
  id: string;
  accountId: string;
  name: string;
  description: string | null;
  ruleType: AlertRuleType;
  enabled: boolean;
  scopeType: AlertRuleScopeType;
  scopeId: string | null;
  deviceType: string | null;
  metric: string;
  conditionType: AlertRuleConditionType;
  threshold: number | null;
  thresholdUnit: string | null;
  baselineMultiplier: number | null;
  minPoints: number | null;
  severity: AlertSeverity;
  cooldownSeconds: number;
  deduplicationWindowSeconds: number;
  notificationChannelIds: string[];
  config: Record<string, unknown>;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export type AlertRuleRequest = z.infer<typeof alertRuleRequestSchema>;

export interface AlertRuleFilters {
  enabled?: boolean;
  ruleType?: AlertRuleType | "all";
  scopeType?: AlertRuleScopeType | "all";
  metric?: string;
}

export interface AlertRuleTestRequest {
  deviceId?: string;
  rule: AlertRuleRequest;
  from?: string;
  to?: string;
}

export interface AlertRuleTestResponse {
  matched: boolean;
  matchCount: number;
  wouldCreateAlert: boolean;
  severity: AlertSeverity;
  previewTitle: string;
  previewDescription: string;
  evaluationStatus: RuleEvaluationStatus;
  evidence: {
    timestamp: string;
    metric: string;
    value: number | null;
    threshold: number | null;
    alertId: string | null;
  }[];
}

export const alertRulePageSize = 100;

export function listAlertRules(filters: AlertRuleFilters = {}, page = 0) {
  return apiRequest<AlertRule[]>(
    `/alert-rules${filterQuery({ ...filters, page, size: alertRulePageSize })}`,
  ).then((rules) => rules.map(parseAlertRule));
}

export function getAlertRule(ruleId: string) {
  return apiRequest<AlertRule>(`/alert-rules/${ruleId}`).then(parseAlertRule);
}

export function createAlertRule(request: AlertRuleRequest) {
  return apiRequest<AlertRule>("/alert-rules", {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseAlertRule);
}

export function updateAlertRule(ruleId: string, request: Partial<AlertRuleRequest>) {
  return apiRequest<AlertRule>(`/alert-rules/${ruleId}`, {
    method: "PUT",
    body: JSON.stringify(request),
  }).then(parseAlertRule);
}

export function deleteAlertRule(ruleId: string) {
  return apiRequest<void>(`/alert-rules/${ruleId}`, { method: "DELETE" });
}

export function enableAlertRule(ruleId: string) {
  return apiRequest<AlertRule>(`/alert-rules/${ruleId}/enable`, { method: "POST" }).then(
    parseAlertRule,
  );
}

export function disableAlertRule(ruleId: string) {
  return apiRequest<AlertRule>(`/alert-rules/${ruleId}/disable`, { method: "POST" }).then(
    parseAlertRule,
  );
}

export function testAlertRule(request: AlertRuleTestRequest) {
  return apiRequest<AlertRuleTestResponse>("/alert-rules/test", {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseRuleEvaluation);
}

export function listEffectiveAlertRules(deviceId: string) {
  return apiRequest<AlertRule[]>(
    `/alert-rules/effective?deviceId=${encodeURIComponent(deviceId)}`,
  ).then((rules) => rules.map(parseAlertRule));
}

function parseAlertRule(rule: AlertRule): AlertRule {
  return { ...rule, ...alertRuleStateSchema.parse(rule) };
}

function parseRuleEvaluation(result: AlertRuleTestResponse): AlertRuleTestResponse {
  return { ...result, ...ruleEvaluationStateSchema.parse(result) };
}
