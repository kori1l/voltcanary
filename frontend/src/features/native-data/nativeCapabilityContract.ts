import { z } from "zod";
import { t, type MessageKey } from "../../i18n";
import { canonicalGuidSchema } from "../../shared/protocolSchemas";
import { NativeFieldKind, type NativeFieldKind as FieldKind } from "./nativeFieldKind";
import { nativeStorageModeSchema } from "./nativeFieldContract";
import { QueryReadMode } from "./nativeQueryContract";

export const DATASET_ACTIONS_PROFILE = "dataset-actions-1";
export const nativeDatasetActionSchema = z.enum([
  "QUERY",
  "INSERT",
  "UPDATE",
  "DELETE",
  "MIGRATE",
  "SHARE",
  "DASHBOARD",
  "IMPORT",
  "HISTORY",
  "TEMPORAL_QUERY",
]);
export const NativeDatasetAction = nativeDatasetActionSchema.enum;
export type NativeDatasetAction = z.infer<typeof nativeDatasetActionSchema>;
export const nativeDatasetCapabilitiesSchema = z
  .object({
    profile: z.literal(DATASET_ACTIONS_PROFILE),
    datasetId: canonicalGuidSchema,
    schemaRevision: z.number().int().positive(),
    generation: canonicalGuidSchema,
    sourceMode: nativeStorageModeSchema,
    actions: z
      .array(nativeDatasetActionSchema)
      .refine((actions) => new Set(actions).size === actions.length),
    unavailableReasons: z.partialRecord(nativeDatasetActionSchema, z.string().min(1)),
  })
  .passthrough()
  .refine((value) =>
    value.actions.every((action) => value.unavailableReasons[action] === undefined),
  );
export type DatasetCapabilities = z.infer<typeof nativeDatasetCapabilitiesSchema>;
export function parseDatasetCapabilities(value: unknown, id: string): DatasetCapabilities {
  const parsed = nativeDatasetCapabilitiesSchema.safeParse(value);
  const expected = canonicalGuidSchema.safeParse(id);
  if (!parsed.success || !expected.success || parsed.data.datasetId !== expected.data)
    throw new Error(t("nativeCapabilities.invalidResponse"));
  return parsed.data;
}
export function capabilitiesMatchHead(
  capabilities: DatasetCapabilities,
  head: { id: string; schemaRevision: number; generation: string },
): boolean {
  return (
    capabilities.datasetId === head.id &&
    capabilities.schemaRevision === head.schemaRevision &&
    capabilities.generation === head.generation
  );
}

export const NATIVE_QUERY_PROFILE = "native-live-sql-1";
export const NATIVE_QUERY_RECORD_ORDER = "SYSTEM_RECORD_ID";
export const nativeQueryMethodSchema = z.enum([
  "eq",
  "ne",
  "lt",
  "le",
  "gt",
  "ge",
  "and",
  "or",
  "not",
  "is_null",
  "is_known",
]);
export const NativeQueryMethod = nativeQueryMethodSchema.enum;
export type NativeQueryMethod = z.infer<typeof nativeQueryMethodSchema>;
export const nativeFilterMethodSchema = nativeQueryMethodSchema.extract([
  NativeQueryMethod.eq,
  NativeQueryMethod.ne,
  NativeQueryMethod.lt,
  NativeQueryMethod.le,
  NativeQueryMethod.gt,
  NativeQueryMethod.ge,
  NativeQueryMethod.is_null,
]);
export type NativeFilterMethod = z.infer<typeof nativeFilterMethodSchema>;
const predicateTypeSchema = z.enum([
  NativeFieldKind.BOOLEAN,
  NativeFieldKind.INT64,
  NativeFieldKind.DECIMAL,
  NativeFieldKind.DATE,
  NativeFieldKind.INSTANT,
  NativeFieldKind.DURATION,
]);
const equalityTypeSchema = z.enum([
  NativeFieldKind.TEXT,
  NativeFieldKind.ENUM,
  NativeFieldKind.REF,
]);
const unique = <T>(values: T[]) => new Set(values).size === values.length;
export const nativeQueryCapabilitiesSchema = z
  .object({
    profile: z.literal(NATIVE_QUERY_PROFILE),
    order: z.literal(NATIVE_QUERY_RECORD_ORDER),
    maxOrderFields: z.number().int().positive(),
    maxPageRows: z.number().int().positive(),
    filterIndexesRequired: z.literal(true),
    referenceConstants: z.literal(false),
    readModes: z.array(z.enum(QueryReadMode)).nonempty().refine(unique),
    snapshot: z
      .object({
        maxRows: z.number().int().positive(),
        maxBytes: z.number().int().positive(),
        ttlSeconds: z.number().int().positive(),
      })
      .passthrough(),
    methods: z.array(nativeQueryMethodSchema).refine(unique),
    predicateFieldTypes: z.array(predicateTypeSchema).refine(unique),
    equalityOnlyFieldTypes: z.array(equalityTypeSchema).refine(unique),
  })
  .passthrough();
/** UI consumers need only this subset; API admission checks the complete owner profile above. */
export type QueryCapabilities = {
  methods?: NativeQueryMethod[];
  predicateFieldTypes?: FieldKind[];
  equalityOnlyFieldTypes?: FieldKind[];
};
const orderedComparisons: NativeFilterMethod[] = [
  NativeQueryMethod.eq,
  NativeQueryMethod.ne,
  NativeQueryMethod.lt,
  NativeQueryMethod.le,
  NativeQueryMethod.gt,
  NativeQueryMethod.ge,
];
const equalityComparisons: NativeFilterMethod[] = [NativeQueryMethod.eq, NativeQueryMethod.ne];
export function filterMethods(
  kind: FieldKind,
  capabilities?: QueryCapabilities,
): NativeFilterMethod[] {
  if (
    !capabilities?.predicateFieldTypes?.includes(kind) &&
    !capabilities?.equalityOnlyFieldTypes?.includes(kind)
  )
    return [];
  const comparisons =
    kind === NativeFieldKind.REF
      ? []
      : capabilities?.predicateFieldTypes?.includes(kind) && kind !== NativeFieldKind.BOOLEAN
        ? orderedComparisons
        : equalityComparisons;
  return [...comparisons, NativeQueryMethod.is_null].filter((method) =>
    capabilities?.methods?.includes(method),
  );
}
export const nativeFilterLabels = {
  eq: "nativeQuery.equals",
  ne: "features.doesNotEqual",
  lt: "features.lessThan",
  le: "features.atMost",
  gt: "features.greaterThan",
  ge: "features.atLeast",
  is_null: "features.isEmpty",
} as const satisfies Record<NativeFilterMethod, MessageKey>;
