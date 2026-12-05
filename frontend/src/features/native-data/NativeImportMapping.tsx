import { NativeFieldKind } from "./nativeFieldKind";
import {
  ImportFormat,
  ImportEmptyValue,
  ImportDecimalSeparator,
  ImportConversionMethod,
  ImportRounding,
  ImportInstantFormat,
  DEFAULT_IMPORT_DECIMAL_SCALE,
  importEmptyValueSchema,
  importDecimalSeparatorSchema,
} from "./nativeImportContract";
import { t } from "../../i18n";
import { useTranslation } from "react-i18next";
import type { Field } from "./nativeDataApi";

export type ImportColumnDraft = {
  field: Field;
  sourceColumn: string;
  included: boolean;
  emptyValue: ImportEmptyValue;
  separator: ImportDecimalSeparator;
};

export function initialImportMapping(fields: Field[]): ImportColumnDraft[] {
  return fields.map((field) => ({
    field,
    sourceColumn: field.label,
    included: true,
    separator: ImportDecimalSeparator.DOT,
    emptyValue:
      field.type === NativeFieldKind.TEXT
        ? ImportEmptyValue.PRESERVE_EMPTY
        : ImportEmptyValue.REJECT,
  }));
}

function conversion({ field, separator }: ImportColumnDraft) {
  switch (field.type) {
    case NativeFieldKind.TEXT:
      return { method: ImportConversionMethod.IDENTITY };
    case NativeFieldKind.INT64:
      return { method: ImportConversionMethod.PARSE_INT64, trim: false };
    case NativeFieldKind.DECIMAL:
      return {
        method: ImportConversionMethod.PARSE_DECIMAL,
        decimalSeparator: separator,
        scale: field.scale ?? DEFAULT_IMPORT_DECIMAL_SCALE,
        rounding: ImportRounding.REJECT,
      };
    case NativeFieldKind.BOOLEAN:
      return {
        method: ImportConversionMethod.PARSE_BOOLEAN,
        trueTokens: ["true"],
        falseTokens: ["false"],
      };
    case NativeFieldKind.DATE:
      return { method: ImportConversionMethod.PARSE_DATE, format: "YYYY-MM-DD" };
    case NativeFieldKind.INSTANT:
      return {
        method: ImportConversionMethod.PARSE_INSTANT,
        format: ImportInstantFormat.RFC3339_OFFSET,
      };
    default:
      return null;
  }
}

export function importColumns(mapping: ImportColumnDraft[], format: ImportFormat) {
  return mapping
    .filter((column) => column.included)
    .map((column) => {
      const { field, sourceColumn, emptyValue } = column;
      const method =
        format === ImportFormat.CSV
          ? conversion(column)
          : { method: ImportConversionMethod.IDENTITY };
      if (!method)
        throw new Error(t("features.useJsonlOrAnExplicitMappingForValue", { value0: field.label }));
      return {
        sourceColumn,
        sourceType: format === ImportFormat.CSV ? NativeFieldKind.TEXT : field.type,
        sourceUnit:
          field.type === NativeFieldKind.DECIMAL || field.type === NativeFieldKind.INT64
            ? (field.unit ?? null)
            : null,
        targetFieldId: field.id,
        emptyValue,
        conversions: [method],
      };
    });
}

export function NativeImportMapping({
  mapping,
  setMapping,
  format,
  keys,
  busy,
}: {
  mapping: ImportColumnDraft[];
  setMapping: (mapping: ImportColumnDraft[]) => void;
  format: ImportFormat;
  keys: string[];
  busy: boolean;
}) {
  const { t } = useTranslation();
  return (
    <fieldset className="form-stack" disabled={busy}>
      <legend>{t("features.columnMapping")}</legend>
      {format === ImportFormat.CSV ? (
        <p>{t("features.putTheMappedColumnsInTheSameOrderAsThe")}</p>
      ) : null}
      {mapping.map((column, index) => {
        const { field } = column;
        function update(change: Partial<ImportColumnDraft>) {
          setMapping(mapping.map((item) => (item === column ? { ...item, ...change } : item)));
        }
        return (
          <section
            key={field.id}
            className="native-field"
            aria-label={t("features.mappingForValue", { value0: field.label })}
          >
            <label>
              <input
                type="checkbox"
                checked={column.included}
                disabled={keys.includes(field.id)}
                onChange={(event) => update({ included: event.target.checked })}
              />{" "}
              {t("features.mapTo")} {field.label}
            </label>
            {column.included ? (
              <>
                <label>
                  {t("features.sourceColumn")}{" "}
                  <input
                    required
                    value={column.sourceColumn}
                    onChange={(event) => update({ sourceColumn: event.target.value })}
                  />
                </label>
                <label>
                  {t("features.emptyString")}{" "}
                  <select
                    value={column.emptyValue}
                    onChange={(event) =>
                      update({ emptyValue: importEmptyValueSchema.parse(event.target.value) })
                    }
                  >
                    <option value={ImportEmptyValue.REJECT}>{t("features.reject")}</option>
                    {field.type === NativeFieldKind.TEXT ? (
                      <option value={ImportEmptyValue.PRESERVE_EMPTY}>
                        {t("features.keepEmptyText")}
                      </option>
                    ) : null}
                    {field.nullable ? (
                      <option value={ImportEmptyValue.AS_NULL}>{t("features.setToNull")}</option>
                    ) : null}
                  </select>
                </label>
                {format === ImportFormat.CSV && field.type === NativeFieldKind.DECIMAL ? (
                  <label>
                    {t("features.decimalSeparator")}{" "}
                    <select
                      value={column.separator}
                      onChange={(event) =>
                        update({
                          separator: importDecimalSeparatorSchema.parse(event.target.value),
                        })
                      }
                    >
                      <option value={ImportDecimalSeparator.DOT}>{t("features.period")}</option>
                      <option value={ImportDecimalSeparator.COMMA}>{t("features.comma")}</option>
                    </select>
                  </label>
                ) : null}
                {format === ImportFormat.CSV && field.type === NativeFieldKind.BOOLEAN ? (
                  <small>{t("features.acceptedValuesAreTrueAndFalse")}</small>
                ) : null}
                {format === ImportFormat.CSV && !conversion(column) ? (
                  <p>{t("features.useJsonlOrAnExplicitMappingForThisColumnType")}</p>
                ) : null}
                {format === ImportFormat.CSV && index > 0 ? (
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() => {
                      const reordered = [...mapping];
                      [reordered[index - 1], reordered[index]] = [column, reordered[index - 1]];
                      setMapping(reordered);
                    }}
                  >
                    {t("features.moveColumnEarlier")}
                  </button>
                ) : null}
              </>
            ) : null}
          </section>
        );
      })}
    </fieldset>
  );
}
