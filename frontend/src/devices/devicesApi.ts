import { MaintenanceStatus, maintenanceStateSchema } from "../maintenance/maintenanceContract";
import { z } from "zod";
import { apiRequest, apiTextRequest } from "../api/client";

export function describeSourceBinding(id: string) {
  return apiRequest<{
    id: string;
    deviceId: string;
    schemaRevision: number;
    currentSchemaRevision: number;
    sourceActive: boolean;
  }>(`/data/source-bindings/${encodeURIComponent(id)}`);
}

export const DeviceStatus = {
  ACTIVE: "ACTIVE",
  DISABLED: "DISABLED",
  OFFLINE: "OFFLINE",
  DECOMMISSIONED: "DECOMMISSIONED",
} as const;
export type DeviceStatus = (typeof DeviceStatus)[keyof typeof DeviceStatus];

export interface Device {
  id: string;
  locationId: string | null;
  name: string;
  type: string;
  manufacturer: string | null;
  model: string | null;
  status: DeviceStatus;
  metadata?: Record<string, unknown> | null;
}

export interface Location {
  id: string;
  name: string;
  description: string | null;
  parentId?: string | null;
  building?: string | null;
  floor?: string | null;
  room?: string | null;
  zone?: string | null;
  tags?: string[];
}

export interface DeviceType {
  code: string;
  displayName: string;
}

export interface DeviceAccount {
  id: string;
  userId: string;
  name: string;
  status: DeviceAccountStatus;
}

export interface DeviceListParams {
  locationId?: string;
  type?: string;
  status?: string;
  search?: string;
  limit?: number;
  offset?: number;
}

export interface LocationListParams {
  search?: string;
  limit?: number;
  offset?: number;
}

export interface CreateLocationRequest {
  parentId?: string | null;
  name: string;
  description?: string | null;
  building?: string | null;
  floor?: string | null;
  room?: string | null;
  zone?: string | null;
  tags?: string[];
}

export interface CreateDeviceRequest {
  locationId: string | null;
  name: string;
  type: string;
  manufacturer?: string | null;
  model?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface SourceProfile {
  mapping?: Record<string, unknown>;
  adapterConfig?: Record<string, unknown>;
  credentialReferences?: Record<string, string>;
  homeRegion?: string | null;
}
export interface CreateDataSourceRequest extends SourceProfile {
  sourceType: string;
  protocol: string;
  externalId: string;
}

export interface DataSource extends SourceProfile {
  configVersion?: string;
  status?: import("./sourceConnection").SourceStatus;
  id: string;
  deviceId: string;
  sourceType: string;
  protocol: string;
  externalId: string;
}

export interface SourceTokenResponse {
  token: string;
  tokenPrefix: string;
}

export interface ImportResponse {
  importedCount: number;
  errors: string[];
}

export interface Sensor {
  id: string;
  deviceId: string;
  name: string;
  type: string;
  unit: string | null;
  metricMapping: string | null;
  metadata: Record<string, unknown> | null;
}

export interface SensorRequest {
  name: string;
  type: string;
  unit?: string | null;
  metricMapping?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface AnalyticsConfig {
  enabled: boolean;
  config: Record<string, unknown>;
}

export const MaintenanceWindowStatus = MaintenanceStatus;
export type MaintenanceWindowStatus = MaintenanceStatus;

export interface MaintenanceWindow {
  id: string;
  accountId: string;
  deviceId: string;
  title: string;
  description: string | null;
  startAt: string;
  endAt: string;
  status: MaintenanceWindowStatus;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
  cancelledAt: string | null;
  cancellationReason: string | null;
  createdBy: string | null;
  updatedBy: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface MaintenanceWindowRequest {
  title: string;
  description?: string | null;
  startAt: string;
  endAt: string;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
}

function query<T extends object>(params: T) {
  const searchParams = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== "" && value !== "all") {
      searchParams.set(key, String(value));
    }
  });
  const value = searchParams.toString();
  return value ? `?${value}` : "";
}

export function listDevices(params: DeviceListParams = {}, signal?: AbortSignal) {
  return apiRequest<Device[]>(`/devices${query(params)}`, { signal }).then((devices) =>
    devices.map(parseDevice),
  );
}

export function getDevice(deviceId: string, signal?: AbortSignal) {
  return apiRequest<Device>(`/devices/${deviceId}`, { signal }).then(parseDevice);
}

export function updateDevice(deviceId: string, request: CreateDeviceRequest) {
  return apiRequest<Device>(`/devices/${deviceId}`, {
    method: "PATCH",
    body: JSON.stringify(request),
  }).then(parseDevice);
}

export function enableDevice(deviceId: string) {
  return apiRequest<Device>(`/devices/${deviceId}/enable`, { method: "POST" }).then(parseDevice);
}

export function disableDevice(deviceId: string) {
  return apiRequest<Device>(`/devices/${deviceId}/disable`, { method: "POST" }).then(parseDevice);
}

export function decommissionDevice(deviceId: string) {
  return apiRequest<Device>(`/devices/${deviceId}/decommission`, { method: "POST" }).then(
    parseDevice,
  );
}

export function requestDeviceDeletion(deviceId: string, deleteHistory: boolean) {
  return apiRequest<{ deviceId: string; status: string }>(
    `/devices/${encodeURIComponent(deviceId)}/deletion`,
    {
      method: "POST",
      body: JSON.stringify({ deleteHistory }),
    },
  );
}

export function listLocations(params: LocationListParams = {}, signal?: AbortSignal) {
  return apiRequest<Location[]>(`/locations${query(params)}`, { signal });
}

export function createLocation(request: CreateLocationRequest | string) {
  const body = typeof request === "string" ? { name: request, description: null } : request;
  return apiRequest<Location>("/locations", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

export function listDeviceTypes() {
  return apiRequest<DeviceType[]>("/device-types");
}

export function getCurrentDeviceAccount(signal?: AbortSignal) {
  return apiRequest<DeviceAccount>("/accounts/current", { signal }).then((account) => ({
    ...account,
    ...deviceAccountStateSchema.parse(account),
  }));
}

export function createDevice(request: CreateDeviceRequest) {
  return apiRequest<Device>("/devices", {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseDevice);
}

export function importDevicesCsv(csv: string) {
  return apiRequest<ImportResponse>("/devices/imports/csv", {
    method: "POST",
    headers: { "Content-Type": "text/plain" },
    body: csv,
  });
}

export function exportDevicesCsv() {
  return apiTextRequest("/devices/export.csv", {
    headers: { Accept: "text/csv" },
  });
}

export function listDataSources(deviceId: string, signal?: AbortSignal) {
  return apiRequest<DataSource[]>(`/devices/${deviceId}/data-sources`, { signal });
}

export function createDataSource(deviceId: string, request: CreateDataSourceRequest) {
  return apiRequest<DataSource>(`/devices/${deviceId}/data-sources`, {
    method: "POST",
    body: JSON.stringify(request),
  });
}

export function updateDataSource(
  deviceId: string,
  dataSourceId: string,
  request: CreateDataSourceRequest,
  expectedConfigVersion?: string,
) {
  const query = expectedConfigVersion
    ? `?expectedConfigVersion=${encodeURIComponent(expectedConfigVersion)}`
    : "";
  return apiRequest<DataSource>(`/devices/${deviceId}/data-sources/${dataSourceId}${query}`, {
    method: "PATCH",
    body: JSON.stringify(request),
  });
}

export function disableDataSource(deviceId: string, dataSourceId: string) {
  return apiRequest<void>(`/devices/${deviceId}/data-sources/${dataSourceId}`, {
    method: "DELETE",
  });
}

export function createDataSourceToken(deviceId: string, dataSourceId: string) {
  return apiRequest<SourceTokenResponse>(
    `/devices/${deviceId}/data-sources/${dataSourceId}/token`,
    {
      method: "POST",
    },
  );
}

export function revokeDataSourceToken(deviceId: string, dataSourceId: string) {
  return apiRequest<void>(`/devices/${deviceId}/data-sources/${dataSourceId}/token/revoke`, {
    method: "POST",
  });
}

export function importDataSourcesCsv(deviceId: string, csv: string) {
  return apiRequest<ImportResponse>(`/devices/${deviceId}/data-sources/imports/csv`, {
    method: "POST",
    headers: { "Content-Type": "text/plain" },
    body: csv,
  });
}

export function exportDataSourcesCsv(deviceId: string) {
  return apiTextRequest(`/devices/${deviceId}/data-sources/export.csv`, {
    headers: { Accept: "text/csv" },
  });
}

export function listSensors(deviceId: string) {
  return apiRequest<Sensor[]>(`/devices/${deviceId}/sensors`);
}

export function createSensor(deviceId: string, request: SensorRequest) {
  return apiRequest<Sensor>(`/devices/${deviceId}/sensors`, {
    method: "POST",
    body: JSON.stringify(request),
  });
}

export function updateSensor(deviceId: string, sensorId: string, request: SensorRequest) {
  return apiRequest<Sensor>(`/devices/${deviceId}/sensors/${sensorId}`, {
    method: "PATCH",
    body: JSON.stringify(request),
  });
}

export function deleteSensor(deviceId: string, sensorId: string) {
  return apiRequest<void>(`/devices/${deviceId}/sensors/${sensorId}`, {
    method: "DELETE",
  });
}

export function getAnalyticsConfig(deviceId: string) {
  return apiRequest<AnalyticsConfig>(`/devices/${deviceId}/analytics-config`);
}

export function updateAnalyticsConfig(deviceId: string, request: AnalyticsConfig) {
  return apiRequest<AnalyticsConfig>(`/devices/${deviceId}/analytics-config`, {
    method: "PATCH",
    body: JSON.stringify(request),
  });
}

export function listMaintenanceWindows(deviceId: string) {
  return apiRequest<MaintenanceWindow[]>(`/devices/${deviceId}/maintenance-windows`).then(
    (windows) => windows.map(parseMaintenanceWindow),
  );
}

export function createMaintenanceWindow(deviceId: string, request: MaintenanceWindowRequest) {
  return apiRequest<MaintenanceWindow>(`/devices/${deviceId}/maintenance-windows`, {
    method: "POST",
    body: JSON.stringify(request),
  }).then(parseMaintenanceWindow);
}

export function cancelMaintenanceWindow(deviceId: string, windowId: string, reason: string) {
  return apiRequest<MaintenanceWindow>(
    `/devices/${deviceId}/maintenance-windows/${windowId}/cancel`,
    {
      method: "POST",
      body: JSON.stringify({ reason }),
    },
  ).then(parseMaintenanceWindow);
}

export function finishMaintenanceWindowNow(deviceId: string, windowId: string) {
  return apiRequest<MaintenanceWindow>(
    `/devices/${deviceId}/maintenance-windows/${windowId}/finish-now`,
    {
      method: "POST",
    },
  ).then(parseMaintenanceWindow);
}

export interface DeviceDeletionReceipt {
  deviceId: string;
  name: string;
  deviceType: string;
  deleteHistory: boolean;
  status: string;
  completedSteps: string;
  lastError: string | null;
  createdAt: string;
}
export function listDeviceDeletions(signal?: AbortSignal) {
  return apiRequest<DeviceDeletionReceipt[]>("/devices/deletions", { signal });
}

export const DeviceAccountStatus = {
  ACTIVE: "ACTIVE",
  DISABLED: "DISABLED",
  DELETED: "DELETED",
} as const;
export type DeviceAccountStatus = (typeof DeviceAccountStatus)[keyof typeof DeviceAccountStatus];

const deviceStateSchema = z.object({ status: z.enum(DeviceStatus) });
const deviceAccountStateSchema = z.object({ status: z.enum(DeviceAccountStatus) });
function parseDevice(device: Device): Device {
  return { ...device, ...deviceStateSchema.parse(device) };
}

function parseMaintenanceWindow(window: MaintenanceWindow): MaintenanceWindow {
  return { ...window, ...maintenanceStateSchema.parse(window) };
}
