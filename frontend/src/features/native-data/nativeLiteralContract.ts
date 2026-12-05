import { z } from "zod";
import { t } from "../../i18n";
import { canonicalGuidSchema } from "../../shared/protocolSchemas";
import { NativeFieldKind } from "./nativeFieldKind";
import { nativeFieldLimits } from "./nativeFieldContract";

export const NativeLiteralKind = { ...NativeFieldKind, NULL: "NULL" } as const;
export const nativeLiteralKindSchema = z.enum(NativeLiteralKind);
export type NativeLiteralKind = z.infer<typeof nativeLiteralKindSchema>;
export const DIMENSIONLESS_UNIT = "1";
export const nativeLiteralLimits = {
  integerDigits: 19,
  minimumInteger: -9223372036854775808n,
  maximumInteger: 9223372036854775807n,
  instantFractionalDigits: 6,
  maximumLongitude: 180,
  maximumLatitude: 90,
} as const;
const ZERO_YEAR_PREFIX = "0000-";
const integerPattern = new RegExp(`^(0|-?[1-9][0-9]{0,${nativeLiteralLimits.integerDigits - 1}})$`);
export const nativeIntegerTextSchema = z
  .string()
  .regex(integerPattern)
  .pipe(
    z.string().refine((value) => {
      const integer = BigInt(value);
      return (
        integer >= nativeLiteralLimits.minimumInteger &&
        integer <= nativeLiteralLimits.maximumInteger
      );
    }),
  );
export const nativeRecordVersionSchema = nativeIntegerTextSchema.pipe(
  z.string().refine((value) => BigInt(value) > 0n),
);
const decimalPattern = new RegExp(
  `^-?(0|[1-9][0-9]{0,${nativeFieldLimits.decimalPrecision - 1}})(\\.[0-9]{1,${nativeFieldLimits.decimalScale}})?$`,
);
export function decimalPrecisionAtScale(value: string, scale?: number): number {
  const [whole, fraction = ""] = value.replace(/^-/, "").split(".");
  const digits = (whole + fraction.padEnd(scale ?? fraction.length, "0")).replace(/^0+/, "");
  return Math.max(1, digits.length);
}
export const nativeDecimalTextSchema = z
  .string()
  .regex(decimalPattern)
  .refine((value) => decimalPrecisionAtScale(value) <= nativeFieldLimits.decimalPrecision);
export const nativeDateSchema = z.iso.date().refine((value) => !value.startsWith(ZERO_YEAR_PREFIX));
export const NATIVE_INSTANT_PATTERN = new RegExp(
  `^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,${nativeLiteralLimits.instantFractionalDigits}})?Z$`,
);
export const nativeInstantSchema = z.iso
  .datetime()
  .regex(NATIVE_INSTANT_PATTERN)
  .refine((value) => !value.startsWith(ZERO_YEAR_PREFIX));
function instantOrderKey(value: string): string {
  const [whole, fraction = ""] = value.replace(/Z$/, "").split(".");
  return `${whole}.${fraction.padEnd(nativeLiteralLimits.instantFractionalDigits, "0")}`;
}
export const nativePointSchema = z
  .object({
    longitude: z
      .number()
      .min(-nativeLiteralLimits.maximumLongitude)
      .max(nativeLiteralLimits.maximumLongitude),
    latitude: z
      .number()
      .min(-nativeLiteralLimits.maximumLatitude)
      .max(nativeLiteralLimits.maximumLatitude),
  })
  .strict();
export const nativeIntervalSchema = z
  .object({ start: nativeInstantSchema, end: nativeInstantSchema.nullable() })
  .strict()
  .refine(
    (interval) =>
      interval.end === null || instantOrderKey(interval.end) >= instantOrderKey(interval.start),
  );
const unit = z
  .string()
  .min(1)
  .refine((value) => Array.from(value).length <= nativeFieldLimits.unitCharacters);
const text = z
  .string()
  .refine((value) => Array.from(value).length <= nativeFieldLimits.textCharacters);
const choice = z
  .string()
  .min(1)
  .refine((value) => Array.from(value).length <= nativeFieldLimits.enumChoiceCharacters);
export const nativeLiteralSchema = z.discriminatedUnion("type", [
  z.object({ type: z.literal(NativeLiteralKind.BOOLEAN), value: z.boolean() }).strict(),
  z
    .object({
      type: z.literal(NativeLiteralKind.INT64),
      value: nativeIntegerTextSchema,
      unit: unit.optional(),
    })
    .strict(),
  z
    .object({ type: z.literal(NativeLiteralKind.DURATION), value: nativeIntegerTextSchema })
    .strict(),
  z
    .object({
      type: z.literal(NativeLiteralKind.DECIMAL),
      value: nativeDecimalTextSchema,
      unit: unit.optional(),
    })
    .strict(),
  z.object({ type: z.literal(NativeLiteralKind.TEXT), value: text }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.ENUM), value: choice }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.DATE), value: nativeDateSchema }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.INSTANT), value: nativeInstantSchema }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.REF), value: canonicalGuidSchema }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.POINT), value: nativePointSchema }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.INTERVAL), value: nativeIntervalSchema }).strict(),
  z.object({ type: z.literal(NativeLiteralKind.NULL), value: z.null() }).strict(),
]);
export type Literal = z.infer<typeof nativeLiteralSchema>;
export function parseNativeLiteral(value: unknown, field: string): Literal {
  const result = nativeLiteralSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeValues.invalidLiteral", { field }));
  return result.data;
}
