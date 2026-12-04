import { t, type MessageKey } from "../i18n";
import { TelemetryFieldType, type TelemetryField } from "./telemetryFieldContract";
const labels: Record<TelemetryFieldType, MessageKey> = {
  [TelemetryFieldType.NUMBER]: "telemetry.fieldType.number",
  [TelemetryFieldType.BOOLEAN]: "telemetry.fieldType.boolean",
  [TelemetryFieldType.STRING]: "telemetry.fieldType.string",
  [TelemetryFieldType.DECIMAL]: "telemetry.fieldType.decimal",
  [TelemetryFieldType.POINT]: "telemetry.fieldType.point",
  [TelemetryFieldType.SPATIAL_REF]: "telemetry.fieldType.spatial_ref",
  [TelemetryFieldType.INSTANT]: "telemetry.fieldType.instant",
};
export function telemetryFieldTypeLabel(type: TelemetryFieldType): string {
  return t(labels[type]);
}
export function telemetryFieldValueLabel(field: TelemetryField): string {
  switch (field.type) {
    case TelemetryFieldType.NUMBER:
      return String(field.value);
    case TelemetryFieldType.BOOLEAN:
      return field.value ? t("features.true") : t("features.false");
    case TelemetryFieldType.STRING:
    case TelemetryFieldType.DECIMAL:
    case TelemetryFieldType.SPATIAL_REF:
    case TelemetryFieldType.INSTANT:
      return field.value;
    case TelemetryFieldType.POINT:
      return t("telemetry.coordinatesValue", field.value);
  }
}
