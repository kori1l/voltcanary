import { apiRequest } from "../api/client";
import { z } from "zod";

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
