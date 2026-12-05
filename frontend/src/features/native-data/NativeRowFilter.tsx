import { NativeCellMode, NativeBooleanToken } from "./nativeCellDraft";
import { NativeFieldKind } from "./nativeFieldKind";
import {
  filterMethods,
  nativeFilterLabels,
  nativeFilterMethodSchema,
  NativeQueryMethod,
  type NativeFilterMethod,
} from "./nativeCapabilityContract";
import { useTranslation } from "react-i18next";
import { useState } from "react";
import type { Field, QueryCapabilities, RowFilter } from "./nativeDataApi";
import { literal } from "./nativeDocuments";

export function NativeRowFilter({
  fields,
  indexes,
  capabilities,
  active,
  busy,
  onFilter,
}: {
  fields: Field[];
  indexes?: string[];
  capabilities?: QueryCapabilities;
  active: RowFilter | null;
  busy: boolean;
  onFilter: (filter: RowFilter | null) => void;
}) {
  const { t } = useTranslation();
  const [fieldId, setFieldId] = useState("");
  const [operator, setOperator] = useState<NativeFilterMethod | "">("");
  const [value, setValue] = useState("");
  const full = capabilities?.predicateFieldTypes ?? [];
  const equality = capabilities?.equalityOnlyFieldTypes ?? [];
  const choices = fields.filter(
    (field) =>
      indexes?.includes(field.id) && (full.includes(field.type) || equality.includes(field.type)),
  );
  const field = choices.find((item) => item.id === fieldId);
  const methods = field ? filterMethods(field.type, capabilities) : [];
  if (!choices.length && !active) return null;

  return (
    <form
      className="action-row"
      aria-label={t("features.filterRecords")}
      onSubmit={(event) => {
        event.preventDefault();
        if (!field || !operator || !methods.includes(operator) || busy) return;
        onFilter({
          fieldId,
          method: operator,
          ...(operator === NativeQueryMethod.is_null
            ? {}
            : { literal: literal(field, { mode: NativeCellMode.VALUE, value }) }),
        });
      }}
    >
      <label>
        {t("features.filterField")}{" "}
        <select
          value={fieldId}
          disabled={busy}
          onChange={(event) => {
            setFieldId(event.target.value);
            setValue("");
            setOperator("");
          }}
        >
          <option value="">{t("features.selectField")}</option>
          {choices.map((item) => (
            <option key={item.id} value={item.id}>
              {item.label}
            </option>
          ))}
        </select>
      </label>
      {field ? (
        <label>
          {t("features.condition")}{" "}
          <select
            required
            value={operator}
            disabled={busy}
            onChange={(event) => {
              const selected = nativeFilterMethodSchema.safeParse(event.target.value);
              setOperator(selected.success ? selected.data : "");
            }}
          >
            <option value="">{t("features.selectCondition")}</option>
            {methods.map((method) => (
              <option key={method} value={method}>
                {t(nativeFilterLabels[method])}
              </option>
            ))}
          </select>
        </label>
      ) : null}
      {field && operator && operator !== NativeQueryMethod.is_null ? (
        <label>
          {t("features.value2")}{" "}
          {[NativeFieldKind.BOOLEAN, NativeFieldKind.ENUM].some((kind) => kind === field.type) ? (
            <select
              required
              value={value}
              disabled={busy}
              onChange={(event) => setValue(event.target.value)}
            >
              <option value="">{t("features.selectValue")}</option>
              {(field.type === NativeFieldKind.BOOLEAN
                ? [NativeBooleanToken.true, NativeBooleanToken.false]
                : (field.values ?? [])
              ).map((item) => (
                <option key={item} value={item}>
                  {field.type === NativeFieldKind.BOOLEAN
                    ? item === NativeBooleanToken.true
                      ? t("features.true")
                      : t("features.false")
                    : item}
                </option>
              ))}
            </select>
          ) : (
            <input
              required={field.type !== NativeFieldKind.TEXT}
              value={value}
              disabled={busy}
              type={field.type === NativeFieldKind.DATE ? "date" : "text"}
              onChange={(event) => setValue(event.target.value)}
            />
          )}
        </label>
      ) : null}
      <button type="submit" className="ghost-button" disabled={busy || !field || !operator}>
        {t("features.applyFilter")}
      </button>
      {active ? (
        <button
          type="button"
          className="ghost-button"
          disabled={busy}
          onClick={() => {
            setFieldId("");
            setOperator("");
            setValue("");
            onFilter(null);
          }}
        >
          {t("features.clearFilter")}
        </button>
      ) : null}
    </form>
  );
}
