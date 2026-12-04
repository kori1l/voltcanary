import { ImportEmptyValue, ImportConversionMethod } from "./nativeImportContract";
import type { MessageKey } from "../../i18n";

import { Trans, useTranslation } from "react-i18next";
import type { Dataset, ImportReview } from "./nativeDataApi";

const emptyKeys = {
  [ImportEmptyValue.REJECT]: "features.reject",
  [ImportEmptyValue.AS_NULL]: "features.setToNull",
  [ImportEmptyValue.PRESERVE_EMPTY]: "features.keepEmptyText",
} satisfies Record<ImportEmptyValue, MessageKey>;
const delimiterKeys: Record<string, MessageKey> = {
  ",": "features.comma",
  ";": "features.semicolon",
  "\t": "features.tab",
};
const conversionKeys = {
  [ImportConversionMethod.IDENTITY]: "features.importConversion.identity",
  [ImportConversionMethod.PARSE_INT64]: "features.importConversion.integer",
  [ImportConversionMethod.PARSE_DECIMAL]: "features.importConversion.decimal",
  [ImportConversionMethod.PARSE_BOOLEAN]: "features.importConversion.boolean",
  [ImportConversionMethod.PARSE_DATE]: "features.importConversion.date",
  [ImportConversionMethod.PARSE_INSTANT]: "features.importConversion.instant",
  [ImportConversionMethod.PARSE_DURATION]: "features.importConversion.duration",
  [ImportConversionMethod.CONVERT_UNIT]: "features.importConversion.unit",
  [ImportConversionMethod.RESOLVE_REF]: "features.importConversion.reference",
} satisfies Record<ImportConversionMethod, MessageKey>;

export function NativeImportReviewMapping({
  diff,
  dataset,
}: {
  diff: ImportReview["typedDiff"];
  dataset: Dataset;
}) {
  const { t } = useTranslation();
  if (!diff.mapping) return null;
  const { format, columns } = diff.mapping;
  const sameRevision =
    diff.target?.datasetId === dataset.id && diff.target.schemaRevision === dataset.schemaRevision;
  const labels = new Map(
    sameRevision ? dataset.definition.fields.map((field) => [field.id, field.label]) : [],
  );
  const delimiter = format.delimiter
    ? delimiterKeys[format.delimiter]
      ? t(delimiterKeys[format.delimiter])
      : format.delimiter
    : null;
  return (
    <details>
      <summary>{t("features.savedColumnMapping")}</summary>
      <p>
        {format.kind} · {format.encoding}
        {delimiter ? t("features.importDelimiterValue", { value: delimiter }) : ""}
        {diff.mappingRevision
          ? t("features.mappingRevisionValue", { value0: diff.mappingRevision })
          : ""}
      </p>
      {diff.target && !sameRevision ? (
        <p>
          <Trans
            i18nKey="features.theMappingTargetsTableSchemaRevisionItsFieldIds"
            values={{ value0: diff.target.schemaRevision }}
          />
        </p>
      ) : null}
      <ul>
        {columns.map((column) => (
          <li key={column.targetFieldId}>
            <strong>
              {column.sourceColumn} → {labels.get(column.targetFieldId) ?? column.targetFieldId}
            </strong>
            <p>
              <Trans
                i18nKey="features.emptyValues2"
                values={{
                  value0: column.sourceType,
                  value1: column.sourceUnit ? ` · ${column.sourceUnit}` : "",
                  value2: t(emptyKeys[column.emptyValue]),
                }}
              />
            </p>
            <details>
              <summary>
                {column.conversions
                  .map((conversion) => t(conversionKeys[conversion.method]))
                  .join(" → ") || t("features.conversions")}
              </summary>
              <pre>{JSON.stringify(column.conversions, null, 2)}</pre>
            </details>
          </li>
        ))}
      </ul>
    </details>
  );
}
