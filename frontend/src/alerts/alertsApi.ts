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

export interface AlertResponse {
  id: string;
  deviceId: string;
  accountId?: string | null;
  sourceEventId?: string | null;
  anomalyId?: string | null;
  riskScoreId?: string | null;
  ruleId?: string | null;
  calculationWindowStart?: string | null;
  calculationWindowEnd?: string | null;
  calculationInputHash?: string | null;
  alertType: string;
  title: string;
  description: string;
  severity: AlertSeverity;
  status: AlertResponseStatus;
  createdAt: string;
  acknowledgedAt?: string | null;
  acknowledgedBy?: string | null;
  resolvedAt?: string | null;
  resolvedBy?: string | null;
  assignedTo?: string | null;
  resolutionReason?: string | null;
}

export interface AlertActionResponse {
  status: AlertResponseStatus;
  alertId?: string;
  id?: string;
}

export interface AlertFilters {
  deviceId?: string;
  status?: string;
  severity?: string;
  alertType?: string;
  ruleId?: string;
  from?: string;
  to?: string;
  limit?: number;
}

export interface AlertSummaryResponse {
  total: number;
  byStatus: Record<string, number>;
  bySeverity: Record<string, number>;
  byDevice: Record<string, number>;
  generatedAt: string;
}

export interface NotificationAttemptResponse {
  id: string;
  alertId?: string | null;
  channelId: string;
  accountId: string;
  channelType: string;
  deliveryEventType: NotificationEventType;
  status: NotificationAttemptResponseStatus;
  retryCount: number;
  maxAttempts: number;
  nextAttemptAt: string;
  retryExhausted: boolean;
  lastErrorCode?: string | null;
  providerResponseSummary?: string | null;
  providerMessageId?: string | null;
  createdAt: string;
  updatedAt: string;
  sentAt?: string | null;
}

export interface NotificationChannelResponse {
  id: string;
  accountId: string;
  name: string;
  channelType: string;
  config: Record<string, unknown>;
  credentialsRef?: string | null;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
}

export const NotificationChannelType = {
  WEBHOOK: "WEBHOOK",
  EMAIL: "EMAIL",
  TELEGRAM: "TELEGRAM",
} as const;
export type NotificationChannelType =
  (typeof NotificationChannelType)[keyof typeof NotificationChannelType];

export interface WebhookNotificationChannelConfig {
  url: string;
}

export interface EmailNotificationChannelConfig {
  recipients: string[];
  cc?: string[];
  bcc?: string[];
  fromAlias?: string;
  subjectPrefix?: string;
}

export interface TelegramNotificationChannelConfig {
  chatId: string;
  parseMode?: "Markdown" | "MarkdownV2" | "HTML";
  disableWebPagePreview?: boolean;
}

export type NotificationChannelConfig =
  | WebhookNotificationChannelConfig
  | EmailNotificationChannelConfig
  | TelegramNotificationChannelConfig
  | Record<string, unknown>;

export interface NotificationChannelRequest {
  name: string;
  channelType: NotificationChannelType;
  config: NotificationChannelConfig;
  credentialsRef?: string | null;
  enabled: boolean;
}

export interface NotificationTestDeliveryRequest {
  sample?: {
    title?: string;
    description?: string;
    alertType?: string;
    severity?: string;
    ruleId?: string;
  };
}

export interface NotificationChannelDiagnosticsResponse {
  channelId: string;
  accountId: string;
  channelType: string;
  enabled: boolean;
  adapterRegistered: boolean;
  lastSuccessfulDeliveryAt?: string | null;
  lastFailureAt?: string | null;
  lastFailureErrorCode?: string | null;
  lastFailureSummary?: string | null;
  retryingCount: number;
  failedCount: number;
  pendingCount: number;
  oldestPendingOrRetryingAgeSeconds?: number | null;
  lastTestAttemptId?: string | null;
  lastTestAttemptStatus?: NotificationAttemptResponse["status"] | null;
  lastTestRetryCount: number;
  lastTestMaxAttempts: number;
  lastTestNextAttemptAt?: string | null;
  lastTestRetryExhausted: boolean;
}

export interface NotificationPreferenceResponse {
  id?: string | null;
  accountId: string;
  userId?: string | null;
  enabled: boolean;
  severities: string[];
  channelTypes: string[];
  deviceIds: string[];
  quietHoursStart?: string | null;
  quietHoursEnd?: string | null;
  timezone: string;
  criticalBypassQuietHours: boolean;
  configurableRuleAlertsEnabled?: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface NotificationPreferenceRequest {
  enabled?: boolean;
  severities?: string[];
  channelTypes?: string[];
  deviceIds?: string[];
  quietHoursStart?: string | null;
  quietHoursEnd?: string | null;
  timezone?: string;
  criticalBypassQuietHours?: boolean;
  configurableRuleAlertsEnabled?: boolean;
}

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

export function listAlerts(filters: AlertFilters = {}) {
  return apiRequest<AlertResponse[]>(`/alerts${query(filters)}`).then((alerts) =>
    alerts.map(parseAlert),
  );
}
export interface AlertPageResponse {
  content: AlertResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
}
export function listAlertPage(
  filters: AlertFilters = {},
  page = 0,
  size = 100,
  signal?: AbortSignal,
) {
  const params = new URLSearchParams(query(filters).replace(/^\?/, ""));
  params.delete("limit");
  params.set("page", String(page));
  params.set("size", String(size));
  return apiRequest<AlertPageResponse>(`/alerts/page?${params}`, { signal }).then((page) => ({
    ...page,
    content: page.content.map(parseAlert),
  }));
}

export function getAlertSummary(filters: AlertFilters = {}) {
  return apiRequest<AlertSummaryResponse>(`/alerts/summary${query(filters)}`);
}

export function listNotificationAttempts(alertId: string) {
  return apiRequest<NotificationAttemptResponse[]>(`/alerts/${alertId}/notification-attempts`).then(
    (attempts) => attempts.map(parseNotificationAttempt),
  );
}

export function listNotificationChannels() {
  return apiRequest<NotificationChannelResponse[]>("/alerts/notification-channels");
}

export function createNotificationChannel(request: NotificationChannelRequest) {
  return apiRequest<NotificationChannelResponse>("/alerts/notification-channels", {
    method: "POST",
    body: JSON.stringify(request),
  });
}

export function enableNotificationChannel(channelId: string) {
  return apiRequest<NotificationChannelResponse>(
    `/alerts/notification-channels/${channelId}/enable`,
    {
      method: "POST",
    },
  );
}

export function disableNotificationChannel(channelId: string) {
  return apiRequest<NotificationChannelResponse>(
    `/alerts/notification-channels/${channelId}/disable`,
    {
      method: "POST",
    },
  );
}

export function deleteNotificationChannel(channelId: string) {
  return apiRequest<void>(`/alerts/notification-channels/${channelId}`, {
    method: "DELETE",
  });
}

export function getNotificationChannelDiagnostics(channelId: string) {
  return apiRequest<NotificationChannelDiagnosticsResponse>(
    `/alerts/notification-channels/${channelId}/diagnostics`,
  ).then(parseNotificationDiagnostics);
}

export function testNotificationChannel(
  channelId: string,
  request: NotificationTestDeliveryRequest = {},
) {
  return apiRequest<NotificationAttemptResponse>(
    `/alerts/notification-channels/${channelId}/test`,
    {
      method: "POST",
      body: JSON.stringify(request),
    },
  ).then(parseNotificationAttempt);
}

export function getNotificationPreference() {
  return apiRequest<NotificationPreferenceResponse>("/alerts/notification-preferences");
}

export function updateNotificationPreference(request: NotificationPreferenceRequest) {
  return apiRequest<NotificationPreferenceResponse>("/alerts/notification-preferences", {
    method: "PUT",
    body: JSON.stringify(request),
  });
}

export const alertRulePageSize = 100;
export function listAlertRules(filters: AlertRuleFilters = {}, page = 0) {
  return apiRequest<AlertRule[]>(
    `/alert-rules${query({ ...filters, page, size: alertRulePageSize })}`,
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

export function acknowledgeAlert(alertId: string) {
  return apiRequest<AlertActionResponse>(`/alerts/${alertId}/ack`, {
    method: "POST",
  }).then(parseAlertAction);
}

export function resolveAlert(alertId: string, reason: string) {
  return apiRequest<AlertActionResponse>(`/alerts/${alertId}/resolve`, {
    method: "POST",
    body: JSON.stringify({ reason }),
  }).then(parseAlertAction);
}

function query(params: object) {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== "" && value !== "all") {
      search.set(key, String(value));
    }
  });
  const value = search.toString();
  return value ? `?${value}` : "";
}

export const AlertResponseStatus = {
  OPEN: "OPEN",
  ACKNOWLEDGED: "ACKNOWLEDGED",
  RESOLVED: "RESOLVED",
} as const;
export type AlertResponseStatus = (typeof AlertResponseStatus)[keyof typeof AlertResponseStatus];

export const NotificationAttemptResponseStatus = {
  PENDING: "PENDING",
  PROCESSING: "PROCESSING",
  SENT: "SENT",
  FAILED: "FAILED",
  RETRYING: "RETRYING",
  DISABLED: "DISABLED",
} as const;
export type NotificationAttemptResponseStatus =
  (typeof NotificationAttemptResponseStatus)[keyof typeof NotificationAttemptResponseStatus];

export const NotificationEventType = {
  ALERT_CREATED: "ALERT_CREATED",
  ALERT_RECOVERED: "ALERT_RECOVERED",
  ALERT_ESCALATED: "ALERT_ESCALATED",
  NOTIFICATION_TEST: "NOTIFICATION_TEST",
  CONFIGURABLE_RULE_MATCHED: "CONFIGURABLE_RULE_MATCHED",
  MANUAL: "MANUAL",
} as const;
export type NotificationEventType =
  (typeof NotificationEventType)[keyof typeof NotificationEventType];

const notificationAttemptStateSchema = z.object({
  deliveryEventType: z.enum(NotificationEventType),
  status: z.enum(NotificationAttemptResponseStatus),
});
const notificationDiagnosticsStateSchema = z.object({
  lastTestAttemptStatus: z.enum(NotificationAttemptResponseStatus).nullish(),
});

function parseNotificationAttempt(
  attempt: NotificationAttemptResponse,
): NotificationAttemptResponse {
  return { ...attempt, ...notificationAttemptStateSchema.parse(attempt) };
}

function parseNotificationDiagnostics(
  diagnostics: NotificationChannelDiagnosticsResponse,
): NotificationChannelDiagnosticsResponse {
  return { ...diagnostics, ...notificationDiagnosticsStateSchema.parse(diagnostics) };
}

export const AlertResponseSeverity = AlertSeverity;
export type AlertResponseSeverity = AlertSeverity;
const alertStateSchema = z.object({
  status: z.enum(AlertResponseStatus),
  severity: z.enum(AlertResponseSeverity),
});
const alertActionStateSchema = z.object({ status: z.enum(AlertResponseStatus) });
function parseAlert(alert: AlertResponse): AlertResponse {
  return { ...alert, ...alertStateSchema.parse(alert) };
}
function parseAlertAction(action: AlertActionResponse): AlertActionResponse {
  return { ...action, ...alertActionStateSchema.parse(action) };
}

function parseAlertRule(rule: AlertRule): AlertRule {
  return { ...rule, ...alertRuleStateSchema.parse(rule) };
}
function parseRuleEvaluation(result: AlertRuleTestResponse): AlertRuleTestResponse {
  return { ...result, ...ruleEvaluationStateSchema.parse(result) };
}
