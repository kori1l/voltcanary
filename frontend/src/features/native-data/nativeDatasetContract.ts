import { nativeQueryCapabilitiesSchema } from "./nativeCapabilityContract";
import { z } from "zod";
import { t } from "../../i18n";
import { canonicalGuidSchema, sha256DigestSchema } from "../../shared/protocolSchemas";
import {
  NativeStorageMode,
  nativeHistoryModeSchema,
  nativeFieldSchema,
  nativeFieldLimits,
  businessKeyTypes,
} from "./nativeFieldContract";

const uniqueIds = (maximum: number) =>
  z
    .array(canonicalGuidSchema)
    .max(maximum)
    .refine((ids) => new Set(ids).size === ids.length);
const definitionShape = {
  id: canonicalGuidSchema,
  revision: z.number().int().positive(),
  label: z
    .string()
    .min(1)
    .refine((value) => Array.from(value).length <= nativeFieldLimits.labelCharacters),
  fields: z.array(nativeFieldSchema).max(nativeFieldLimits.collectionFields),
  keyFieldIds: uniqueIds(nativeFieldLimits.keyFields),
  storage: z
    .object({
      mode: z.literal(NativeStorageMode.NATIVE),
      history: nativeHistoryModeSchema,
      indexedFieldIds: uniqueIds(nativeFieldLimits.indexedFields),
    })
    .strict(),
};
const fieldsCoherent = (definition: {
  fields: z.infer<typeof nativeFieldSchema>[];
  keyFieldIds: string[];
  storage: { indexedFieldIds: string[] };
}) => {
  const fields = new Map(definition.fields.map((field) => [field.id, field]));
  return (
    fields.size === definition.fields.length &&
    definition.keyFieldIds.every((id) => {
      const field = fields.get(id);
      return field && !field.nullable && businessKeyTypes.includes(field.type);
    }) &&
    definition.storage.indexedFieldIds.every((id) => fields.has(id))
  );
};
const historicalDefinitionSchema = z.object(definitionShape).passthrough().refine(fieldsCoherent);
const currentDefinitionSchema = z
  .object({
    ...definitionShape,
    generation: canonicalGuidSchema,
    dataVersion: z.number().int().positive(),
    systemFields: z.object({ recordIdFieldId: canonicalGuidSchema }).passthrough(),
  })
  .passthrough()
  .refine(fieldsCoherent)
  .refine(
    (definition) =>
      definition.fields.length > 0 &&
      !definition.fields.some((field) => field.id === definition.systemFields.recordIdFieldId),
  );
export const nativeDatasetDescriptionSchema = z
  .object({
    id: canonicalGuidSchema,
    schemaRevision: z.number().int().positive(),
    generation: canonicalGuidSchema,
    dataVersion: z.number().int().positive(),
    schemaDigest: sha256DigestSchema,
    accessScopeDigest: sha256DigestSchema,
    storageProfile: z.literal("native-dense-1"),
    liveQueryReady: z.boolean(),
    historyReady: z.boolean(),
    readyIndexedFields: uniqueIds(nativeFieldLimits.indexedFields),
    queryCapabilities: nativeQueryCapabilitiesSchema,
    definition: currentDefinitionSchema,
  })
  .passthrough()
  .refine(
    (value) =>
      value.id === value.definition.id &&
      value.schemaRevision === value.definition.revision &&
      value.generation === value.definition.generation &&
      value.dataVersion === value.definition.dataVersion &&
      value.readyIndexedFields.every((id) => value.definition.storage.indexedFieldIds.includes(id)),
  );
export const nativeHistoricalSchema = z
  .object({
    recordIdFieldId: canonicalGuidSchema,
    schemaDigest: sha256DigestSchema,
    definition: historicalDefinitionSchema,
    firstDataVersion: z.number().int().positive(),
    lastDataVersion: z.number().int().positive(),
    maxQueryCuts: z.number().int().positive(),
  })
  .passthrough()
  .refine(
    (value) =>
      value.firstDataVersion <= value.lastDataVersion &&
      !value.definition.fields.some((field) => field.id === value.recordIdFieldId),
  );

export function parseDatasetDescription(value: unknown, datasetId: string) {
  const parsed = nativeDatasetDescriptionSchema.safeParse(value);
  const expected = canonicalGuidSchema.safeParse(datasetId);
  if (!parsed.success || !expected.success || parsed.data.id !== expected.data)
    throw new Error(t("nativeFields.invalidResponse"));
  return parsed.data;
}
export function parseHistoricalSchema(value: unknown, datasetId: string) {
  const parsed = nativeHistoricalSchema.safeParse(value);
  const expected = canonicalGuidSchema.safeParse(datasetId);
  if (!parsed.success || !expected.success || parsed.data.definition.id !== expected.data)
    throw new Error(t("nativeFields.invalidResponse"));
  return parsed.data;
}
