import { HttpStatus } from "../api/httpStatus";
import { type DashboardTimeMode, type DashboardTimePreset } from "./dashboardTimeContract";
import { DashboardErrorCode } from "./dashboardEvidenceContract";
import {
  capabilityValueTypeSchema,
  type CapabilityValueType,
  widgetDataKindSchema,
  type WidgetDataKind,
} from "./dashboardCapabilityContract";
import {
  widgetSettingTypeSchema,
  widgetSettingSectionSchema,
  type WidgetSettingType,
  type WidgetSettingSection,
} from "./widgetSettingContract";
import { dashboardScopeModeSchema, type DashboardScopeMode } from "./dashboardScopeContract";
import { t } from "../i18n";
import { apiRequest, apiResponseRequest, ApiError, sessionIdentityRevision } from "../api/client";
import type { DashboardDefinition } from "./dashboardsApi";

/** Unsaved preview uses the ordinary owner-read pipeline without creating a dashboard. */
export function previewDashboardDefinition(definition: DashboardDefinition, signal?: AbortSignal) {
  return apiRequest<DashboardQueryBatch>("/dashboards/preview/query", {
    method: "POST",
    body: JSON.stringify({ definition }),
    signal,
  });
}

export const WidgetType = {
  FLEET_COUNT: "fleet-count",
  LATEST_VALUE: "latest-value",
  TIME_SERIES: "time-series",
  METRIC_SUMMARY: "metric-summary",
  INCIDENT_LIST: "incident-list",
  MAINTENANCE_AGENDA: "maintenance-agenda",
  RISK_LIST: "risk-list",
  QUALITY_AND_FRESHNESS: "quality-and-freshness",
  LOCATION_MATRIX: "location-matrix",
  PREDICTION_EVIDENCE: "prediction-evidence",
  CONTEXT_NOTE: "context-note",
  ENERGY_PERIOD: "energy-period",
  PEAK_AND_RANKING: "peak-and-ranking",
  ESTIMATED_COST: "estimated-cost",
  UPTIME_OR_CYCLE: "uptime-or-cycle",
  VEHICLE_MAP: "vehicle-map",
  VEHICLE_VALUE: "vehicle-value",
  VEHICLE_TIMELINE: "vehicle-timeline",
  CONFIGURED_RECORDS: "configured-records",
  RULE_WINDOW_RESULT: "rule-window-result",
} as const;
export type WidgetType = (typeof WidgetType)[keyof typeof WidgetType];
export interface DashboardScope {
  workspaceId?: string;
  accountId?: string;
  mode?: DashboardScopeMode;
  deviceIds?: string[];
  locationIds?: string[];
  includeSubtree?: boolean;
  deviceTypes?: string[];
  locationTags?: string[];
}
export interface DashboardTime {
  mode?: DashboardTimeMode;
  preset?: DashboardTimePreset;
  timezone?: string;
  from?: string;
  to?: string;
}
export interface DashboardQueryRequest {
  revision?: number;
  draftEtag?: string;
  runtimeContext?: { scope?: DashboardScope; time?: DashboardTime };
  forceRefresh?: boolean;
  widgetIds?: string[];
}
export interface QueryFrame {
  from: string;
  to: string;
  asOf: string;
  timezone: string;
  override: boolean;
  compareFrom: string | null;
  compareTo: string | null;
  comparisonBasis: string;
}
export const WidgetPanelStatus = {
  READY: "ready",
  NO_DATA: "no_data",
  UNAVAILABLE: "unavailable",
  NO_ACCESS: "no_access",
  UNSUPPORTED: "unsupported",
  INVALID: "invalid",
  VALID: "valid",
} as const;
export type WidgetPanelStatus = (typeof WidgetPanelStatus)[keyof typeof WidgetPanelStatus];
export interface WidgetQueryPanel {
  widgetId: string;
  status: WidgetPanelStatus;
  data: Record<string, unknown> | null;
  contextHash: string;
  time: QueryFrame | null;
  requestedCount: number;
  evaluatedCount: number;
  receivedAt: string;
  measuredAt: string | null;
  provenance: Record<string, unknown>;
  errorCode: string | null;
  explanation: string | null;
}
export interface DashboardQueryBatch {
  dashboardId: string;
  revision: number;
  draftEtag: string | null;
  contextHash: string;
  asOf: string;
  returnedAt: string;
  cached: boolean;
  panels: WidgetQueryPanel[];
  scopes?: Record<string, { devices: unknown[]; locations: unknown[] }>;
}
export interface WidgetPresentationSetting {
  key: string;
  type: WidgetSettingType;
  section: WidgetSettingSection;
  group: string;
  label: string;
  groupKey?: string | null;
  labelKey?: string | null;
  defaultValue: boolean | string | null;
  choices: { value: string; label: string; labelKey?: string | null }[];
  maxLength: number | null;
}
export interface WidgetCapabilities {
  version: number;
  dataKind: WidgetDataKind;
  valueTypes: CapabilityValueType[];
  binding: {
    modes: DashboardScopeMode[];
    maxDevices: number;
    sourceRequired: boolean;
    metricRequired: boolean;
  };
  visualizations: string[];
  visualizationValueTypes?: Record<string, CapabilityValueType[]>;
  settings: WidgetPresentationSetting[];
}
export interface WidgetManifest {
  capabilities?: WidgetCapabilities;
  visualizations?: string[];
  type: WidgetType | string;
  typeVersion: number;
  title: string;
  resultType: string;
  supported: boolean;
  dependency: string | null;
  reducers: string[];
  units: string[];
  maxSeries: number;
  maxDetailDevices: number;
  maxRows: number;
  timeBasis: string;
  sizeConstraints?: {
    desktopMinColumns: number;
    tabletMinColumns: number;
    mobileMinColumns: number;
    minRows: number;
  };
}
export async function queryDashboard(
  id: string,
  request: DashboardQueryRequest,
  signal?: AbortSignal,
  onProgress?: (batch: DashboardQueryBatch) => void,
): Promise<DashboardQueryBatch> {
  if (onProgress) return progressiveDashboard(id, request, signal, onProgress);
  const batch = await apiRequest<DashboardQueryBatch>(
    `/dashboards/${encodeURIComponent(id)}/query`,
    {
      method: "POST",
      body: JSON.stringify(request),
      signal,
    },
  );
  return expandDashboardBatch(id, batch);
}
function expandDashboardBatch(id: string, batch: DashboardQueryBatch): DashboardQueryBatch {
  return {
    ...batch,
    panels: batch.panels.map((panel) => {
      const scope =
        typeof panel.data?.scopeRef === "string" ? batch.scopes?.[panel.data.scopeRef] : undefined;
      return {
        ...panel,
        data: panel.data && scope ? { ...panel.data, ...scope } : panel.data,
        provenance: {
          ...panel.provenance,
          detailsPath: `/dashboards/${encodeURIComponent(id)}/query-snapshots/${encodeURIComponent(panel.contextHash)}/panels/${encodeURIComponent(panel.widgetId)}`,
        },
      };
    }),
  };
}
async function progressiveDashboard(
  id: string,
  request: DashboardQueryRequest,
  signal: AbortSignal | undefined,
  onProgress: (batch: DashboardQueryBatch) => void,
): Promise<DashboardQueryBatch> {
  const identity = sessionIdentityRevision();
  const response = await apiResponseRequest(
    `/dashboards/${encodeURIComponent(id)}/query-progressive`,
    { method: "POST", body: JSON.stringify(request), signal },
  );
  if (!response.body) throw new ApiError(t("dashboards.progressiveResponseUnavailable"), 503);
  const reader = response.body.getReader(),
    decoder = new TextDecoder();
  let buffered = "",
    result: DashboardQueryBatch | null = null,
    complete = false;
  const scopes: NonNullable<DashboardQueryBatch["scopes"]> = {};
  const consume = (line: string) => {
    if (signal?.aborted) throw new DOMException("Obsolete read", "AbortError");
    if (identity !== sessionIdentityRevision())
      throw new ApiError(t("dashboards.authenticationScopeChanged"), 401);
    const value = JSON.parse(line) as DashboardQueryBatch & {
      complete?: boolean;
      errorCode?: string;
      explanation?: string;
    };
    if (value.errorCode)
      throw new ApiError(
        value.explanation ?? t("dashboards.dashboardReadUnavailable"),
        value.errorCode === DashboardErrorCode.NO_ACCESS
          ? HttpStatus.FORBIDDEN
          : HttpStatus.SERVICE_UNAVAILABLE,
        value.errorCode,
      );
    if (value.complete) {
      if (value.contextHash !== result?.contextHash)
        throw new ApiError(t("dashboards.invalidDashboardCompletion"), 503);
      complete = true;
      return;
    }
    if (result && (result.contextHash !== value.contextHash || result.asOf !== value.asOf))
      throw new ApiError(t("dashboards.dashboardSnapshotChangedDuringDelivery"), 503);
    Object.assign(scopes, value.scopes);
    const group = expandDashboardBatch(id, { ...value, scopes });
    const panels = new Map(result?.panels.map((panel) => [panel.widgetId, panel]) ?? []);
    group.panels.forEach((panel) => panels.set(panel.widgetId, panel));
    result = { ...group, panels: [...panels.values()] };
    onProgress(result);
  };
  try {
    while (true) {
      const chunk = await reader.read();
      if (chunk.done) break;
      buffered += decoder.decode(chunk.value, { stream: true });
      if (buffered.length > 20_000_000)
        throw new ApiError(t("dashboards.dashboardResponseExceedsDeliveryBudget"), 503);
      let newline: number;
      while ((newline = buffered.indexOf("\n")) >= 0) {
        const line = buffered.slice(0, newline);
        buffered = buffered.slice(newline + 1);
        if (line.trim()) consume(line);
      }
    }
    buffered += decoder.decode();
    if (buffered.trim()) consume(buffered);
    if (!complete || !result)
      throw new ApiError(t("dashboards.dashboardDeliveryEndedBeforeCompletion"), 503);
    return result;
  } finally {
    // Closing the stream cannot change a result or an error that is already decided.
    await reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}
export function getDashboardPanelInformation(path: string, signal?: AbortSignal) {
  return apiRequest<WidgetQueryPanel>(path, { signal });
}
export function validateDashboardQuery(
  id: string,
  request: DashboardQueryRequest,
  signal?: AbortSignal,
) {
  return apiRequest<DashboardQueryBatch>(`/dashboards/${encodeURIComponent(id)}/query-validation`, {
    method: "POST",
    body: JSON.stringify(request),
    signal,
  });
}
export function listWidgetTypes(signal?: AbortSignal) {
  return apiRequest<WidgetManifest[]>("/dashboard-widget-types", { signal }).then((items) =>
    items.map((item) =>
      item.capabilities
        ? {
            ...item,
            capabilities: {
              ...item.capabilities,
              dataKind: widgetDataKindSchema.parse(item.capabilities.dataKind),
              valueTypes: item.capabilities.valueTypes.map((value) =>
                capabilityValueTypeSchema.parse(value),
              ),
              visualizationValueTypes:
                item.capabilities.visualizationValueTypes == null
                  ? undefined
                  : Object.fromEntries(
                      Object.entries(item.capabilities.visualizationValueTypes).map(
                        ([view, values]) => [
                          view,
                          values.map((value) => capabilityValueTypeSchema.parse(value)),
                        ],
                      ),
                    ),
              settings: item.capabilities.settings.map((setting) => ({
                ...setting,
                type: widgetSettingTypeSchema.parse(setting.type),
                section: widgetSettingSectionSchema.parse(setting.section),
              })),
              binding: {
                ...item.capabilities.binding,
                modes: item.capabilities.binding.modes.map((mode) =>
                  dashboardScopeModeSchema.parse(mode),
                ),
              },
            },
          }
        : item,
    ),
  );
}

export const IncidentMode = { ACTIVE: "ACTIVE", CREATED: "CREATED" } as const;
export type IncidentMode = (typeof IncidentMode)[keyof typeof IncidentMode];
