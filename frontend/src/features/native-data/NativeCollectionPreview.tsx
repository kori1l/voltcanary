import {
  NativeFieldKind,
  nativeFieldKindSchema,
  nativeFieldLimits,
  nativeHistoryModeSchema,
  NativeHistoryMode,
  NativeStorageMode,
} from "./nativeFieldContract";
import { Trans, useTranslation } from "react-i18next";
import { z } from "zod";
import {
  ReferenceTargetKind,
  referenceTargetSchema,
  referenceResourceLabels,
} from "./nativeReferenceContract";
import { fieldTypeLabel } from "./nativeDocuments";
import "./NativeCollectionPreview.css";

const MAX_PREVIEW_FIELDS = nativeFieldLimits.collectionFields;

const fieldPreviewSchema = z
  .object({
    id: z.string().min(1),
    label: z.string().min(1),
    type: nativeFieldKindSchema,
    nullable: z.boolean(),
    unit: z.string().optional(),
    values: z.array(z.string()).optional(),
    maxLength: z.number().int().nonnegative().optional(),
    precision: z.number().int().nonnegative().optional(),
    scale: z.number().int().nonnegative().optional(),
    target: referenceTargetSchema.optional(),
  })
  .passthrough();
const collectionPreviewSchema = z
  .object({
    label: z.string().refine((label) => label.trim().length > 0),
    fields: z.array(fieldPreviewSchema).min(1).max(MAX_PREVIEW_FIELDS),
    keyFieldIds: z.array(z.string()),
    storage: z
      .object({
        mode: z.literal(NativeStorageMode.NATIVE),
        history: nativeHistoryModeSchema,
        indexedFieldIds: z.array(z.string()),
      })
      .passthrough(),
  })
  .passthrough()
  .refine((definition) => {
    const ids = new Set(definition.fields.map((field) => field.id));
    return (
      ids.size === definition.fields.length &&
      [definition.keyFieldIds, definition.storage.indexedFieldIds].every(
        (keys) => new Set(keys).size === keys.length && keys.every((key) => ids.has(key)),
      )
    );
  });
export type NativeCollectionDefinition = z.infer<typeof collectionPreviewSchema>;

/** Display admission only; the signed owner/compiler remains the authority boundary. */
export function readNativeCollectionDefinition(value: unknown): NativeCollectionDefinition | null {
  const result = collectionPreviewSchema.safeParse(value);
  return result.success ? result.data : null;
}

export function NativeCollectionPreview({
  definition,
}: {
  definition: NativeCollectionDefinition;
}) {
  const { t } = useTranslation();
  const fields = definition.fields;
  const labels = (ids: string[]) =>
    ids.map((id) => fields.find((field) => field.id === id)?.label ?? id).join(", ");
  return (
    <section className="native-schema-preview" aria-label={t("features.tableSchemaPreview")}>
      <h3>{definition.label}</h3>
      <ul>
        {fields.map((field) => (
          <li key={field.id}>
            {field.label}: {fieldTypeLabel(field.type)}
            {field.unit && field.unit !== "1" ? ` (${field.unit})` : ""}
            {field.nullable ? t("features.allowsEmpty") : t("features.required2")}
            {field.type === NativeFieldKind.TEXT && field.maxLength
              ? t("features.maximumValueCharacters", { value0: field.maxLength })
              : ""}
            {field.type === NativeFieldKind.ENUM && field.values?.length
              ? t("features.allowedValuesValue", { value0: field.values.join(", ") })
              : ""}
            {field.type === NativeFieldKind.DECIMAL &&
            field.precision !== undefined &&
            field.scale !== undefined
              ? t("features.precisionValueScaleValue", {
                  value0: field.precision,
                  value1: field.scale,
                })
              : ""}
            {field.target
              ? ` · ${field.target.kind === ReferenceTargetKind.DATASET ? t("nativeReference.tableIdentity", { id: field.target.datasetId }) : t(referenceResourceLabels[field.target.resourceKind])}`
              : ""}
          </li>
        ))}
      </ul>
      <p>
        <Trans
          i18nKey="features.uniqueKey2"
          values={{
            value0:
              labels(definition.keyFieldIds) || t("features.automaticallyAssignedRowIdentity"),
          }}
        />
      </p>
      <p>
        <Trans
          i18nKey="features.indexedColumns2"
          values={{ value0: labels(definition.storage.indexedFieldIds) || t("features.none") }}
        />
      </p>
      <p>
        <Trans
          i18nKey="features.keepRowRevisions3"
          values={{
            value0:
              definition.storage.history === NativeHistoryMode.REVISIONS
                ? t("features.yes")
                : t("design.no"),
          }}
        />
      </p>
    </section>
  );
}
