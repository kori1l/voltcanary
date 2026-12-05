import { z } from "zod";
import { nativeFieldKindSchema } from "./nativeFieldKind";
import { NativeImportStatus } from "./nativeImportStates";

export const ImportMode = {
  ATOMIC_INSERT: "ATOMIC_INSERT",
  ATOMIC_UPSERT: "ATOMIC_UPSERT",
  STAGED_REPLACE: "STAGED_REPLACE",
  CHUNKED_UPSERT: "CHUNKED_UPSERT",
} as const;
export type ImportMode = (typeof ImportMode)[keyof typeof ImportMode];
/** Durable progress is narrower than the review/API status vocabulary. */
export const ImportProgressState = {
  RUNNING: "RUNNING",
  PARTIAL: "PARTIAL",
  SUCCEEDED: "SUCCEEDED",
  CANCELLED: "CANCELLED",
  FAILED: "FAILED",
} as const;
export const nativeImportProgressSchema = z
  .object({
    jobId: z.string(),
    status: z.enum(ImportProgressState),
    revision: z.number().int().positive(),
    committedRows: z.number().int().nonnegative(),
    chunkSize: z.number().int().positive(),
    generation: z.string(),
    dataVersion: z.number().int().nonnegative(),
    outcomeCode: z.string().nullable(),
  })
  .passthrough();
export const ImportFormat = { CSV: "CSV", JSONL: "JSONL" } as const;
export type ImportFormat = (typeof ImportFormat)[keyof typeof ImportFormat];
export const ImportEmptyValue = {
  REJECT: "REJECT",
  AS_NULL: "AS_NULL",
  PRESERVE_EMPTY: "PRESERVE_EMPTY",
} as const;
export type ImportEmptyValue = (typeof ImportEmptyValue)[keyof typeof ImportEmptyValue];
export const ImportDecimalSeparator = { DOT: ".", COMMA: "," } as const;
export type ImportDecimalSeparator =
  (typeof ImportDecimalSeparator)[keyof typeof ImportDecimalSeparator];
export const ImportRounding = { REJECT: "REJECT", HALF_EVEN: "HALF_EVEN" } as const;
export const ImportInstantFormat = {
  RFC3339_OFFSET: "RFC3339_OFFSET",
  LOCAL_DATE_TIME: "YYYY-MM-DD HH:mm:ss",
} as const;
export const ImportConversionMethod = {
  IDENTITY: "identity",
  PARSE_INT64: "parse_int64",
  PARSE_DECIMAL: "parse_decimal",
  PARSE_BOOLEAN: "parse_boolean",
  PARSE_DATE: "parse_date",
  PARSE_INSTANT: "parse_instant",
  PARSE_DURATION: "parse_duration",
  CONVERT_UNIT: "convert_unit",
  RESOLVE_REF: "resolve_ref",
} as const;
export type ImportConversionMethod =
  (typeof ImportConversionMethod)[keyof typeof ImportConversionMethod];
export const importModeSchema = z.enum(ImportMode);
export const importFormatSchema = z.enum(ImportFormat);
export const importEmptyValueSchema = z.enum(ImportEmptyValue);
export const importDecimalSeparatorSchema = z.enum(ImportDecimalSeparator);

export const IMPORT_ENCODING = "UTF-8";
export const INITIAL_IMPORT_MAPPING_REVISION = 1;
export const IMPORT_REVIEW_REVISION = 1;
export const MAX_IMPORT_ROW_BYTES = 1_048_576;
export const DEFAULT_IMPORT_DECIMAL_SCALE = 0;

const count = z.number().int().nonnegative();
export const nativeImportCapabilitiesSchema = z
  .object({
    modes: z.array(importModeSchema),
    formats: z.array(importFormatSchema),
    maxSourceBytes: z.number().int().positive(),
    maxAtomicRows: z.number().int().positive(),
    maxReplacementRows: z.number().int().positive(),
    maxChunkedRows: z.number().int().positive(),
  })
  .passthrough();

const conversionSchema = z.object({ method: z.enum(ImportConversionMethod) }).passthrough();
export const nativeImportColumnsSchema = z
  .array(
    z
      .object({
        sourceColumn: z.string().min(1),
        sourceType: nativeFieldKindSchema,
        sourceUnit: z.string().nullable(),
        targetFieldId: z.string().min(1),
        emptyValue: importEmptyValueSchema,
        conversions: z.array(conversionSchema),
      })
      .passthrough(),
  )
  .nonempty();
export const savedImportMappingSchema = z
  .object({
    format: z
      .object({
        kind: importFormatSchema,
        encoding: z.string(),
        delimiter: z.string().optional(),
        header: z.array(z.string()).optional(),
      })
      .passthrough(),
    columns: nativeImportColumnsSchema,
  })
  .passthrough();
export type SavedImportMapping = z.infer<typeof savedImportMappingSchema>;
export const nativeImportReviewSchema = z
  .object({
    id: z.string(),
    status: z.enum(NativeImportStatus),
    reviewDigest: z.string(),
    expiresAt: z.string(),
    totalRows: count.nullable(),
    processedRows: count,
    unprocessedRows: count.nullable(),
    validRows: count,
    invalidRows: count,
    validationComplete: z.boolean(),
    displayedErrorsTruncated: z.boolean(),
    errors: z.array(z.object({ recordOrdinal: count, code: z.string() }).passthrough()),
    typedDiff: z
      .object({
        idempotencyKey: z.string(),
        inserts: count,
        updates: count,
        deletes: count,
        mapping: savedImportMappingSchema.optional(),
        mappingRevision: count.optional(),
        target: z.object({ datasetId: z.string(), schemaRevision: count }).optional(),
      })
      .passthrough(),
    progress: nativeImportProgressSchema.nullable(),
    outcomeCode: z.string().nullable(),
  })
  .passthrough()
  .refine(
    (value) =>
      value.progress === null ||
      (value.status === value.progress.status && value.outcomeCode === value.progress.outcomeCode),
    "Import response does not match durable progress",
  );
export type ImportReview = z.infer<typeof nativeImportReviewSchema>;
