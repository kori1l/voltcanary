import { telemetryFieldSchema, type TelemetryField } from "./telemetryFieldContract";
import { apiRequest } from "../api/client";
export type { TelemetryField } from "./telemetryFieldContract";
export function getTelemetryFields(deviceId: string, sourceId?: string, signal?: AbortSignal) {
  return apiRequest<TelemetryField[]>(
    `/telemetry/devices/${deviceId}/fields${sourceId ? `?${new URLSearchParams({ sourceId })}` : ""}`,
    { signal },
  ).then((fields) => fields.map((field) => telemetryFieldSchema.parse(field)));
}
