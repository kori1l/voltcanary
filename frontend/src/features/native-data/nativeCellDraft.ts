import { z } from "zod";
import { t } from "../../i18n";
import { NativeFieldKind, numericFieldTypes, type Field } from "./nativeFieldContract";
import {
  DIMENSIONLESS_UNIT,
  NativeLiteralKind,
  parseNativeLiteral,
  decimalPrecisionAtScale,
  type Literal,
  nativePointSchema,
} from "./nativeLiteralContract";

export const nativeCellModeSchema = z.enum(["UNCHANGED", "VALUE", "NULL"]);
export const NativeCellMode = nativeCellModeSchema.enum;
export const nativeCellDraftSchema = z
  .object({ mode: nativeCellModeSchema, value: z.string(), secondary: z.string().optional() })
  .strict();
export type CellDraft = z.infer<typeof nativeCellDraftSchema>;
export const NATIVE_REFERENCE_INPUT_PATTERN = z.regexes.guid.source;
export const nativeBooleanTokenSchema = z.enum(["false", "true"]);
export const NativeBooleanToken = nativeBooleanTokenSchema.enum;
const booleanInputSchema = nativeBooleanTokenSchema.transform(
  (value) => value === NativeBooleanToken.true,
);
const referenceInputSchema = z.guid().transform((value) => value.toLowerCase());
const coordinateInputSchema = z.string().trim().min(1).pipe(z.coerce.number());
export const nativePointInputSchema = z
  .object({ longitude: coordinateInputSchema, latitude: coordinateInputSchema })
  .pipe(nativePointSchema);

export function literalFromCell(field: Field, cell: CellDraft): Literal {
  const draft = nativeCellDraftSchema.safeParse(cell);
  if (
    !draft.success ||
    draft.data.mode === NativeCellMode.UNCHANGED ||
    (draft.data.mode === NativeCellMode.NULL && !field.nullable)
  )
    throw new Error(t("nativeValues.invalidCellMode", { field: field.label }));
  if (draft.data.mode === NativeCellMode.NULL) return { type: NativeLiteralKind.NULL, value: null };
  cell = draft.data;
  let value: unknown = cell.value;
  switch (field.type) {
    case NativeFieldKind.BOOLEAN: {
      const result = booleanInputSchema.safeParse(cell.value);
      if (!result.success)
        throw new Error(t("nativeValues.invalidLiteral", { field: field.label }));
      value = result.data;
      break;
    }
    case NativeFieldKind.REF: {
      const result = referenceInputSchema.safeParse(cell.value);
      if (!result.success)
        throw new Error(t("nativeValues.invalidLiteral", { field: field.label }));
      value = result.data;
      break;
    }
    case NativeFieldKind.POINT: {
      const result = nativePointInputSchema.safeParse({
        longitude: cell.value,
        latitude: cell.secondary,
      });
      if (!result.success)
        throw new Error(t("nativeValues.invalidLiteral", { field: field.label }));
      value = result.data;
      break;
    }
    case NativeFieldKind.INTERVAL:
      value = { start: cell.value, end: cell.secondary || null };
      break;
  }
  const literal = parseNativeLiteral(
    {
      type: field.type,
      value,
      ...(numericFieldTypes.includes(field.type) ? { unit: field.unit ?? DIMENSIONLESS_UNIT } : {}),
    },
    field.label,
  );
  const invalidEnum =
    literal.type === NativeLiteralKind.ENUM && !field.values?.includes(literal.value);
  const invalidText =
    literal.type === NativeLiteralKind.TEXT &&
    field.maxLength !== undefined &&
    Array.from(literal.value).length > field.maxLength;
  const invalidDecimal =
    literal.type === NativeLiteralKind.DECIMAL &&
    ((field.scale !== undefined && (literal.value.split(".")[1]?.length ?? 0) > field.scale) ||
      (field.precision !== undefined &&
        decimalPrecisionAtScale(literal.value, field.scale) > field.precision));
  if (invalidEnum || invalidText || invalidDecimal)
    throw new Error(t("nativeValues.invalidLiteral", { field: field.label }));
  return literal;
}
