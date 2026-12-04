import { z } from "zod";

export const MAX_TELEMETRY_FIELDS = 32;

export const TelemetryFieldType = {
  NUMBER: "number",
  BOOLEAN: "boolean",
  STRING: "string",
  DECIMAL: "decimal",
  POINT: "point",
  SPATIAL_REF: "spatial_ref",
  INSTANT: "instant",
} as const;
export type TelemetryFieldType = (typeof TelemetryFieldType)[keyof typeof TelemetryFieldType];
export const telemetryFieldTypeSchema = z.enum(TelemetryFieldType);
export const telemetryFieldValueSchema = z.discriminatedUnion("type", [
  z
    .object({ type: z.literal(TelemetryFieldType.NUMBER), value: z.number().finite() })
    .passthrough(),
  z.object({ type: z.literal(TelemetryFieldType.BOOLEAN), value: z.boolean() }).passthrough(),
  z.object({ type: z.literal(TelemetryFieldType.STRING), value: z.string() }).passthrough(),
  z.object({ type: z.literal(TelemetryFieldType.DECIMAL), value: z.string() }).passthrough(),
  z
    .object({
      type: z.literal(TelemetryFieldType.POINT),
      value: z.object({ longitude: z.number().finite(), latitude: z.number().finite() }),
    })
    .passthrough(),
  z.object({ type: z.literal(TelemetryFieldType.SPATIAL_REF), value: z.string() }).passthrough(),
  z.object({ type: z.literal(TelemetryFieldType.INSTANT), value: z.string() }).passthrough(),
]);
export type TelemetryFieldValue = z.infer<typeof telemetryFieldValueSchema>;
export const telemetryFieldSchema = telemetryFieldValueSchema.and(
  z.object({
    key: z.string(),
    label: z.string(),
    unit: z.string(),
    display: z.boolean(),
    sourceId: z.string(),
    recordedAt: z.string(),
  }),
);
export type TelemetryField = z.infer<typeof telemetryFieldSchema>;
