import { z } from "zod";
import { canonicalGuidSchema } from "../../shared/protocolSchemas";
import { referenceTargetSchema } from "./nativeReferenceContract";

import { NativeFieldKind, nativeFieldKindSchema } from "./nativeFieldKind";
export { NativeFieldKind, nativeFieldKindSchema } from "./nativeFieldKind";
export const nativeFieldLimits = {
  labelCharacters: 256,
  unitCharacters: 32,
  textCharacters: 8192,
  enumChoices: 64,
  enumChoiceCharacters: 256,
  decimalPrecision: 38,
  decimalScale: 12,
  collectionFields: 64,
  keyFields: 4,
  indexedFields: 8,
} as const;
const textWithMaximum = (maximum: number) =>
  z.string().refine((value) => Array.from(value).length <= maximum);
const label = textWithMaximum(nativeFieldLimits.labelCharacters).refine(
  (value) => value.length > 0,
);
const unit = textWithMaximum(nativeFieldLimits.unitCharacters);
const precision = z.number().int().positive().max(nativeFieldLimits.decimalPrecision);
const scale = z.number().int().nonnegative().max(nativeFieldLimits.decimalScale);
const maxLength = z.number().int().positive().max(nativeFieldLimits.textCharacters);
const choices = z
  .array(
    textWithMaximum(nativeFieldLimits.enumChoiceCharacters).refine((value) => value.length > 0),
  )
  .nonempty()
  .max(nativeFieldLimits.enumChoices)
  .refine((values) => new Set(values).size === values.length);
const base = { id: canonicalGuidSchema, label, nullable: z.boolean() };
// Consumers can inspect optional metadata while the wire parser enforces the exact variant.
const fieldEnvelopeSchema = z.object({
  ...base,
  type: nativeFieldKindSchema,
  unit: unit.optional(),
  values: choices.optional(),
  maxLength: maxLength.optional(),
  precision: precision.optional(),
  scale: scale.optional(),
  target: referenceTargetSchema.optional(),
});
export type Field = z.infer<typeof fieldEnvelopeSchema>;
export const nativeFieldSchema: z.ZodType<Field> = z.discriminatedUnion("type", [
  z.object({ ...base, type: z.literal(NativeFieldKind.TEXT), maxLength }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.BOOLEAN) }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.INT64), unit }).strict(),
  z
    .object({ ...base, type: z.literal(NativeFieldKind.DECIMAL), unit, precision, scale })
    .strict()
    .refine((field) => field.scale <= field.precision),
  z.object({ ...base, type: z.literal(NativeFieldKind.DATE) }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.INSTANT) }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.DURATION) }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.ENUM), values: choices }).strict(),
  z
    .object({ ...base, type: z.literal(NativeFieldKind.REF), target: referenceTargetSchema })
    .strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.INTERVAL) }).strict(),
  z.object({ ...base, type: z.literal(NativeFieldKind.POINT) }).strict(),
]);

export const businessKeyTypes: NativeFieldKind[] = [
  NativeFieldKind.TEXT,
  NativeFieldKind.ENUM,
  NativeFieldKind.INT64,
  NativeFieldKind.DATE,
  NativeFieldKind.INSTANT,
  NativeFieldKind.REF,
];
export const numericFieldTypes: NativeFieldKind[] = [
  NativeFieldKind.INT64,
  NativeFieldKind.DECIMAL,
];
export const nativeStorageModeSchema = z.enum(["NATIVE", "EXTERNAL", "PROJECTED"]);
export const NativeStorageMode = nativeStorageModeSchema.enum;
export const nativeHistoryModeSchema = z.enum(["NONE", "REVISIONS"]);
export const NativeHistoryMode = nativeHistoryModeSchema.enum;

const advertisedLiteralSchema = z.object({
  oneOf: z.array(z.object({ properties: z.object({ type: z.object({ const: z.string() }) }) })),
});
export function advertisedCreationTypes(literal: unknown): NativeFieldKind[] {
  const parsed = advertisedLiteralSchema.safeParse(literal);
  if (!parsed.success) return [];
  const advertised = new Set(parsed.data.oneOf.map((variant) => variant.properties.type.const));
  return nativeFieldKindSchema.options.filter((kind) => advertised.has(kind));
}
