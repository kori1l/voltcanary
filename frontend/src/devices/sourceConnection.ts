import { z } from "zod";
import { apiRequest } from "../api/client";
import { t } from "../i18n";
import type { DataSource } from "./devicesApi";

export enum Connector {
  Http = "HTTP_POLLING",
  Modbus = "MODBUS_TCP",
  Opc = "OPC_UA",
}
export const connectorSchema = z.enum(Connector);
export enum SourceKind {
  SmartPlug = "SMART_PLUG",
  Sensor = "SENSOR",
  Simulator = "SIMULATOR",
  Mqtt = "MQTT",
  Api = "API",
  Csv = "CSV",
  Custom = "CUSTOM",
}
export enum SourceProtocol {
  Rest = "REST",
  Mqtt = "MQTT",
  Csv = "CSV",
  Webhook = "WEBHOOK",
  Vendor = "VENDOR_API",
}
export const sourceProtocolSchema = z.union([z.enum(SourceProtocol), connectorSchema]);
export const sourceKindSchema = z.enum(SourceKind);
export enum SourceStatus {
  Active = "ACTIVE",
  Disabled = "DISABLED",
  Revoked = "REVOKED",
}
const MAX_READING_AGE_MS = 10 * 60_000;
const revision = z.string().regex(/^[1-9]\d*$/);
const ownerSchema = z.object({
  deviceId: z.string(),
  id: z.string(),
  sourceType: z.string(),
  protocol: z.string(),
  externalId: z.string(),
  configVersion: revision,
  status: z.enum(SourceStatus),
});
const time = z.iso.datetime({ offset: true });
const evidenceSchema = z.object({
  deviceId: z.string(),
  dataSourceId: z.string(),
  configVersion: revision,
  evaluatedAt: time,
  readings: z.array(
    z.object({
      metric: z.string().trim().min(1),
      value: z.number(),
      unit: z.string().nullish(),
      recordedAt: time,
      receivedAt: time,
    }),
  ),
});
export async function checkSource(deviceId: string, selected: DataSource, signal: AbortSignal) {
  const invalid = () => new Error(t("devices.sourceConfirmationIsIncomplete"));
  if (selected.deviceId !== deviceId) throw invalid();
  const result = ownerSchema.safeParse(
    await apiRequest<unknown>(`/devices/${deviceId}/data-sources/${selected.id}`, { signal }),
  );
  if (!result.success) throw invalid();
  const owner = result.data;
  if (
    owner.deviceId !== deviceId ||
    owner.id !== selected.id ||
    owner.sourceType !== selected.sourceType ||
    owner.protocol !== selected.protocol ||
    owner.externalId !== selected.externalId
  )
    throw invalid();
  if (owner.status !== SourceStatus.Active) return null;
  const response = evidenceSchema.safeParse(
    await apiRequest<unknown>(
      `/telemetry/devices/${deviceId}/sources/${owner.id}/evidence?configVersion=${owner.configVersion}`,
      { signal },
    ),
  );
  if (!response.success) throw invalid();
  const evidence = response.data;
  if (
    evidence.deviceId !== deviceId ||
    evidence.dataSourceId !== owner.id ||
    evidence.configVersion !== owner.configVersion
  )
    throw invalid();
  const now = Date.parse(evidence.evaluatedAt);
  const latest = evidence.readings
    .filter((row) => Date.parse(row.receivedAt) <= now && Date.parse(row.recordedAt) <= now)
    .sort((a, b) => Date.parse(b.recordedAt) - Date.parse(a.recordedAt))[0];
  return latest
    ? { ...latest, stale: now - Date.parse(latest.recordedAt) > MAX_READING_AGE_MS }
    : null;
}
