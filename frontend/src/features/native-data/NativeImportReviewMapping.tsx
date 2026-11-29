import { t } from "../../i18n";

import { Trans, useTranslation } from "react-i18next";
import type { Dataset, ImportReview } from "./nativeDataApi";

const emptyLabels = {
  REJECT: "Reject",
  get AS_NULL() {
    return t("features.setToNull");
  },
  get PRESERVE_EMPTY() {
    return t("features.keepEmptyText");
  },
};
const delimiterLabels: Record<string, string> = { ",": "Comma", ";": "Semicolon", "\t": "Tab" };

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
    ? (delimiterLabels[format.delimiter] ?? format.delimiter)
    : null;
  return (
    <details>
      <summary>{t("features.savedColumnMapping")}</summary>
      <p>
        {format.kind} · {format.encoding}
        {delimiter ? ` · ${delimiter} delimiter` : ""}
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
                  value2: emptyLabels[column.emptyValue],
                }}
              />
            </p>
            <details>
              <summary>
                {column.conversions.map((conversion) => conversion.method).join(" → ") ||
                  t("features.conversions")}
              </summary>
              <pre>{JSON.stringify(column.conversions, null, 2)}</pre>
            </details>
          </li>
        ))}
      </ul>
    </details>
  );
}
