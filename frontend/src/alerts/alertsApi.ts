import { filterQuery } from "../api/filterQuery";
import { apiRequest } from "../api/client";
import { z } from "zod";
import { AlertSeverity } from "./alertRuleContract";
// The review prototypes in the frontend root read alert rules through this module.
/** What a person can do with an alert. */
export const AlertAction = {
  ACKNOWLEDGE: "ack",
  RESOLVE: "resolve",
} as const;
export type AlertAction = (typeof AlertAction)[keyof typeof AlertAction];

export { listEffectiveAlertRules, type AlertRule } from "./alertRulesApi";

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

export function listAlerts(filters: AlertFilters = {}) {
  return apiRequest<AlertResponse[]>(`/alerts${filterQuery(filters)}`).then((alerts) =>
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
  const params = new URLSearchParams(filterQuery(filters).replace(/^\?/, ""));
  params.delete("limit");
  params.set("page", String(page));
  params.set("size", String(size));
  return apiRequest<AlertPageResponse>(`/alerts/page?${params}`, { signal }).then((page) => ({
    ...page,
    content: page.content.map(parseAlert),
  }));
}

export function getAlertSummary(filters: AlertFilters = {}) {
  return apiRequest<AlertSummaryResponse>(`/alerts/summary${filterQuery(filters)}`);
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

export const AlertResponseStatus = {
  OPEN: "OPEN",
  ACKNOWLEDGED: "ACKNOWLEDGED",
  RESOLVED: "RESOLVED",
} as const;

export type AlertResponseStatus = (typeof AlertResponseStatus)[keyof typeof AlertResponseStatus];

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
