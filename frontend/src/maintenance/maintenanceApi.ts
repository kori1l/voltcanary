import { ALL_FILTER } from "../shared/filterValues";
import {
  MaintenanceOutcomeType,
  MaintenanceOutcomeSeverity,
  MaintenanceOutcomeSource,
  maintenanceOutcomeStateSchema,
  MaintenanceStatus,
  type MaintenanceStatusFilter,
  maintenanceStateSchema,
} from "./maintenanceContract";
export {
  MaintenanceOutcomeType,
  MaintenanceOutcomeSeverity,
  MaintenanceOutcomeSource,
} from "./maintenanceContract";
import { apiRequest } from "../api/client";

export const MaintenanceOperationStatus = MaintenanceStatus;
export type MaintenanceOperationStatus = MaintenanceStatus;
export interface MaintenanceOperationDevice {
  deviceId: string;
  deviceName: string;
  deviceType: string | null;
  locationId: string | null;
  locationName: string | null;
  windowId: string;
  status: MaintenanceOperationStatus;
}

export interface MaintenanceOperation {
  id: string;
  accountId: string;
  title: string;
  description: string | null;
  startAt: string;
  endAt: string;
  status: MaintenanceOperationStatus;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
  cancelledAt: string | null;
  cancellationReason: string | null;
  devices: MaintenanceOperationDevice[];
  createdBy: string | null;
  updatedBy: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface MaintenanceOperationRequest {
  title: string;
  description?: string | null;
  deviceIds: string[];
  startAt: string;
  endAt: string;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
}

export interface MaintenanceOutcomeRequest {
  deviceId: string;
  maintenanceWindowId?: string | null;
  observedAt: string;
  resolvedAt?: string | null;
  outcomeType: MaintenanceOutcomeType;
  failureMode?: string | null;
  component?: string | null;
  severity?: MaintenanceOutcomeSeverity | null;
  downtimeMinutes?: number | null;
  technicianNotes?: string | null;
  source?: MaintenanceOutcomeSource | null;
  confidence?: number | null;
}

export interface MaintenanceOutcome {
  id: string;
  accountId: string;
  deviceId: string;
  operationId: string;
  maintenanceWindowId: string | null;
  observedAt: string;
  resolvedAt: string | null;
  outcomeType: MaintenanceOutcomeType;
  failureMode: string | null;
  component: string | null;
  severity: MaintenanceOutcomeSeverity | null;
  downtimeMinutes: number | null;
  technicianNotes: string | null;
  source: MaintenanceOutcomeSource;
  confidence: number;
  createdBy: string | null;
  updatedBy: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface MaintenanceOperationListParams {
  from?: string;
  to?: string;
  deviceIds?: string[];
  locationId?: string;
  status?: MaintenanceStatusFilter;
  includeCancelled?: boolean;
  limit?: number;
  offset?: number;
}

function query(params: MaintenanceOperationListParams) {
  const searchParams = new URLSearchParams();
  if (params.from) searchParams.set("from", params.from);
  if (params.to) searchParams.set("to", params.to);
  if (params.locationId && params.locationId !== ALL_FILTER)
    searchParams.set("locationId", params.locationId);
  if (params.status && params.status !== ALL_FILTER) searchParams.set("status", params.status);
  if (params.includeCancelled) searchParams.set("includeCancelled", "true");
  if (params.limit !== undefined) searchParams.set("limit", String(params.limit));
  if (params.offset !== undefined) searchParams.set("offset", String(params.offset));
  params.deviceIds?.forEach((deviceId) => searchParams.append("deviceIds", deviceId));
  const value = searchParams.toString();
  return value ? `?${value}` : "";
}

export function listMaintenanceOperations(
  params: MaintenanceOperationListParams = {},
  signal?: AbortSignal,
) {
  return apiRequest<MaintenanceOperation[]>(`/maintenance-operations${query(params)}`, {
    signal,
  }).then((operations) => operations.map(parseMaintenanceOperation));
}
export function getMaintenanceOperation(id: string, signal?: AbortSignal) {
  return apiRequest<MaintenanceOperation>(`/maintenance-operations/${id}`, { signal }).then(
    parseMaintenanceOperation,
  );
}

export function createMaintenanceOperation(request: MaintenanceOperationRequest) {
  return apiRequest<MaintenanceOperation>("/maintenance-operations", {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseMaintenanceOperation);
}

export function updateMaintenanceOperation(
  operationId: string,
  request: MaintenanceOperationRequest,
) {
  return apiRequest<MaintenanceOperation>(`/maintenance-operations/${operationId}`, {
    method: "PATCH",
    body: JSON.stringify(request),
  }).then(parseMaintenanceOperation);
}

export function cancelMaintenanceOperation(operationId: string, reason: string) {
  return apiRequest<MaintenanceOperation>(`/maintenance-operations/${operationId}/cancel`, {
    method: "POST",
    body: JSON.stringify({ reason }),
  }).then(parseMaintenanceOperation);
}

export function finishMaintenanceOperationNow(operationId: string) {
  return apiRequest<MaintenanceOperation>(`/maintenance-operations/${operationId}/finish-now`, {
    method: "POST",
  }).then(parseMaintenanceOperation);
}

export function createMaintenanceOutcome(operationId: string, request: MaintenanceOutcomeRequest) {
  return apiRequest<MaintenanceOutcome>(`/maintenance-operations/${operationId}/outcomes`, {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseMaintenanceOutcome);
}

export function listMaintenanceOutcomes(operationId: string) {
  return apiRequest<MaintenanceOutcome[]>(`/maintenance-operations/${operationId}/outcomes`).then(
    (outcomes) => outcomes.map(parseMaintenanceOutcome),
  );
}

function parseMaintenanceOperation(operation: MaintenanceOperation): MaintenanceOperation {
  return {
    ...operation,
    ...maintenanceStateSchema.parse(operation),
    devices: operation.devices.map((device) => ({
      ...device,
      ...maintenanceStateSchema.parse(device),
    })),
  };
}

function parseMaintenanceOutcome(outcome: MaintenanceOutcome): MaintenanceOutcome {
  return { ...outcome, ...maintenanceOutcomeStateSchema.parse(outcome) };
}
