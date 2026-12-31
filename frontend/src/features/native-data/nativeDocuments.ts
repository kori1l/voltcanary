import { NATIVE_LANGUAGE_VERSION, NativeDocumentKind } from "./nativeDocumentContract";
import { NativeCellMode, literalFromCell as literal, type CellDraft } from "./nativeCellDraft";
import { NativeLiteralKind, DIMENSIONLESS_UNIT } from "./nativeLiteralContract";
import {
  numericFieldTypes,
  NativeFieldKind,
  nativeFieldKindSchema,
  advertisedCreationTypes,
  NativeStorageMode,
  NativeHistoryMode,
} from "./nativeFieldContract";
import {
  advertisedReferenceKinds,
  DraftReferenceKind,
  ReferenceTargetKind,
  type DraftReference,
  type ReferenceResourceKind,
} from "./nativeReferenceContract";
import { RowMutationOperation, parseRowMutationOperation } from "./nativeRowMutationContract";
import { t, type MessageKey } from "../../i18n";
import {
  target,
  type Dataset,
  type Document,
  type Language,
  type Literal,
  type Review,
  type Row,
} from "./nativeDataApi";

const INITIAL_COLLECTION_SCHEMA_REVISION = 1;
const nativeFieldDefaults = {
  maxTextCharacters: 120,
  decimalPrecision: 18,
  decimalScale: 3,
} as const;

export type FieldDraft = {
  key: string;
  label: string;
  type: NativeFieldKind;
  nullable: boolean;
  unit: string;
  indexed: boolean;
  businessKey: boolean;
  reference?: DraftReference;
  choices?: string;
};
export type CollectionDraft = { label: string; fields: FieldDraft[]; history: boolean };
export const editableTypes = nativeFieldKindSchema.options;
export { businessKeyTypes } from "./nativeFieldContract";
export const enumChoices = (choices = "") =>
  choices.split(/\r?\n/).filter((choice) => choice.trim().length > 0);
const fieldTypeLabelKeys = new Map<string, MessageKey>([
  [NativeFieldKind.TEXT, "nativeField.text"],
  [NativeFieldKind.BOOLEAN, "nativeField.boolean"],
  [NativeFieldKind.INT64, "features.wholeNumber"],
  [NativeFieldKind.DECIMAL, "nativeField.decimal"],
  [NativeFieldKind.DATE, "nativeField.date"],
  [NativeFieldKind.INSTANT, "nativeField.instant"],
  [NativeFieldKind.DURATION, "nativeField.duration"],
  [NativeFieldKind.ENUM, "nativeField.enum"],
  [NativeFieldKind.REF, "nativeField.reference"],
  [NativeFieldKind.INTERVAL, "features.timeInterval"],
  [NativeFieldKind.POINT, "nativeField.point"],
]);
export function fieldTypeLabel(type: string): string {
  const key = fieldTypeLabelKeys.get(type);
  return key ? t(key) : type;
}
export function publishedCreationTypes(language: Language | null): NativeFieldKind[] {
  return advertisedCreationTypes(language?.registry.$defs.Literal).filter(
    (type) => type !== NativeFieldKind.REF || publishedReferenceKinds(language).length > 0,
  );
}
export function publishedReferenceKinds(language: Language | null): ReferenceResourceKind[] {
  return advertisedReferenceKinds(language?.registry.$defs.Collection);
}
export const newField = (key: string): FieldDraft => ({
  key,
  label: "",
  type: NativeFieldKind.TEXT,
  nullable: false,
  unit: DIMENSIONLESS_UNIT,
  indexed: false,
  businessKey: false,
});
function reservedFieldId(
  reserved: Pick<Review, "fieldIdsByKey">,
  field: Pick<FieldDraft, "key" | "label">,
): string {
  const id = reserved.fieldIdsByKey?.[field.key];
  if (!id) throw new Error(t("features.fieldIdentifierWasNotReserved", { value0: field.label }));
  return id;
}
export function collectionDocument(
  draft: CollectionDraft,
  reserved: Pick<Review, "resourceId" | "fieldIdsByKey">,
): Document {
  const fields = draft.fields.map((field) => ({
    id: reservedFieldId(reserved, field),
    label: field.label,
    type: field.type,
    nullable: field.businessKey ? false : field.nullable,
    ...(field.type === NativeFieldKind.TEXT
      ? { maxLength: nativeFieldDefaults.maxTextCharacters }
      : {}),
    ...(field.type === NativeFieldKind.ENUM ? { values: enumChoices(field.choices) } : {}),
    ...(field.type === NativeFieldKind.DECIMAL
      ? { precision: nativeFieldDefaults.decimalPrecision, scale: nativeFieldDefaults.decimalScale }
      : {}),
    ...(numericFieldTypes.includes(field.type) ? { unit: field.unit } : {}),
    ...(field.type === NativeFieldKind.REF && field.reference
      ? {
          target:
            field.reference.kind === DraftReferenceKind.SELF
              ? { kind: ReferenceTargetKind.DATASET, datasetId: reserved.resourceId }
              : field.reference,
        }
      : {}),
  }));
  return {
    language: NATIVE_LANGUAGE_VERSION,
    kind: NativeDocumentKind.COLLECTION,
    spec: {
      id: reserved.resourceId,
      revision: INITIAL_COLLECTION_SCHEMA_REVISION,
      label: draft.label,
      fields,
      keyFieldIds: draft.fields
        .filter((field) => field.businessKey)
        .map((field) => reservedFieldId(reserved, field)),
      storage: {
        mode: NativeStorageMode.NATIVE,
        history: draft.history ? NativeHistoryMode.REVISIONS : NativeHistoryMode.NONE,
        indexedFieldIds: draft.fields
          .filter((field) => field.indexed)
          .map((field) => reservedFieldId(reserved, field)),
      },
    },
  };
}
export { literalFromCell as literal } from "./nativeCellDraft";
export type { CellDraft } from "./nativeCellDraft";
export function mutationDocument(
  dataset: Dataset,
  reserved: Review,
  key: string,
  operation: RowMutationOperation,
  cells: Record<string, CellDraft>,
  row?: Row,
): Document {
  operation = parseRowMutationOperation(operation);
  const keys = dataset.definition.keyFieldIds;
  const keyPairs = keys.map((id) => {
    if (row) return { fieldId: id, literal: row.values[id] };
    const field = dataset.definition.fields.find((candidate) => candidate.id === id);
    if (!field) throw new Error(t("features.keyFieldIsMissingFromTheTable"));
    return { fieldId: id, literal: literal(field, cells[id]) };
  });
  if (!keys.length && row)
    keyPairs.push({
      fieldId: dataset.definition.systemFields.recordIdFieldId,
      literal: { type: NativeFieldKind.REF, value: row.recordId },
    });
  const values =
    operation === RowMutationOperation.DELETE
      ? []
      : dataset.definition.fields
          .filter(
            (field) =>
              !keys.includes(field.id) && cells[field.id]?.mode !== NativeCellMode.UNCHANGED,
          )
          .map((field) => ({ fieldId: field.id, literal: literal(field, cells[field.id]) }));
  return {
    language: NATIVE_LANGUAGE_VERSION,
    kind: NativeDocumentKind.MUTATION,
    spec: {
      target: target(dataset),
      mutationId: reserved.mutationId,
      reviewId: reserved.reviewId,
      idempotencyKey: key,
      operation,
      key: keyPairs,
      values,
      expectedRowVersion: row?.recordVersion ?? null,
      targetPrecondition: {
        mode: NativeStorageMode.NATIVE,
        generation: dataset.generation,
        dataVersion: dataset.dataVersion,
      },
    },
  };
}
export function displayLiteral(value?: Literal): string {
  if (!value) return t("nativeValues.unavailable");
  switch (value.type) {
    case NativeLiteralKind.NULL:
      return t("nativeValues.empty");
    case NativeLiteralKind.BOOLEAN:
      return value.value ? t("features.true") : t("features.false");
    case NativeLiteralKind.DURATION:
      return t("nativeValues.microseconds", { value: value.value });
    case NativeLiteralKind.POINT:
      return t("nativeValues.point", value.value);
    case NativeLiteralKind.INTERVAL:
      return value.value.end === null
        ? t("nativeValues.openInterval", { start: value.value.start })
        : t("nativeValues.interval", value.value);
    case NativeLiteralKind.INT64:
    case NativeLiteralKind.DECIMAL:
      return `${value.value}${value.unit && value.unit !== DIMENSIONLESS_UNIT ? ` ${value.unit}` : ""}`;
    case NativeLiteralKind.TEXT:
    case NativeLiteralKind.ENUM:
    case NativeLiteralKind.DATE:
    case NativeLiteralKind.INSTANT:
    case NativeLiteralKind.REF:
      return value.value;
  }
}
