import {
  telemetryFieldTypeSchema,
  type TelemetryFieldType,
} from "../telemetry/telemetryFieldContract";
import { apiRequest } from "../api/client";
export interface FieldRule {
  path: string;
  key: string;
  label: string;
  type: TelemetryFieldType;
  unit: string;
  store: boolean;
  display: boolean;
}
export interface TelemetryTemplate {
  id: string;
  name: string;
  deviceType: string | null;
  version: number;
  policy: { fields: FieldRule[] };
}
export function listTelemetryTemplates() {
  return apiRequest<TelemetryTemplate[]>("/devices/telemetry-templates").then((items) =>
    items.map(validateTemplate),
  );
}
export function saveTelemetryTemplate(
  template: Omit<TelemetryTemplate, "id" | "version"> & { id?: string; version?: number },
) {
  return apiRequest<TelemetryTemplate>(
    `/devices/telemetry-templates${template.id ? `/${template.id}` : ""}`,
    { method: template.id ? "PUT" : "POST", body: JSON.stringify(template) },
  ).then(validateTemplate);
}
function validateTemplate(template: TelemetryTemplate): TelemetryTemplate {
  return {
    ...template,
    policy: {
      ...template.policy,
      fields: template.policy.fields.map((field) => ({
        ...field,
        type: telemetryFieldTypeSchema.parse(field.type),
      })),
    },
  };
}
export function assignTelemetryTemplate(
  templateId: string | null,
  targets: { deviceId: string; sourceId: string }[],
  deviceType?: string,
) {
  return apiRequest<{ assigned: number }>("/devices/telemetry-templates/assign", {
    method: "POST",
    body: JSON.stringify({ templateId, targets, deviceType }),
  });
}
