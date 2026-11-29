import { t } from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState, type FormEvent } from "react";
import {
  businessKeyTypes,
  enumChoices,
  newField,
  typeLabels,
  type CollectionDraft,
} from "./nativeDocuments";
import type { Summary } from "./nativeDataApi";

export function CollectionForm({
  busy,
  types,
  tables,
  resourceKinds,
  onPrepare,
  onCancel,
}: {
  busy: boolean;
  types: string[];
  tables: Summary[];
  resourceKinds: string[];
  onPrepare: (draft: CollectionDraft) => void;
  onCancel: () => void;
}) {
  const { t } = useTranslation();
  const [draft, setDraft] = useState<CollectionDraft>({
    label: "",
    fields: [newField("field0")],
    history: false,
  });
  const [sequence, setSequence] = useState(1);
  const invalidChoices = draft.fields.some(
    (field) => field.type === "ENUM" && choiceError(field.choices),
  );
  function submit(event: FormEvent) {
    event.preventDefault();
    if (!invalidChoices) onPrepare(draft);
  }
  return (
    <form className="panel native-editor" onSubmit={submit}>
      <h2>{t("features.createTable")}</h2>
      <fieldset disabled={busy}>
        <label>
          {t("features.tableName")}{" "}
          <input
            required
            maxLength={256}
            value={draft.label}
            onChange={(event) => setDraft({ ...draft, label: event.target.value })}
          />
        </label>
        <div className="native-fields">
          {draft.fields.map((field, index) => {
            const update = (patch: Partial<typeof field>) =>
              setDraft({
                ...draft,
                fields: draft.fields.map((item) =>
                  item.key === field.key ? { ...item, ...patch } : item,
                ),
              });
            const complex = field.type === "INTERVAL" || field.type === "POINT";
            return (
              <section
                className="native-field"
                key={field.key}
                aria-label={t("features.columnValue", { value0: index + 1 })}
              >
                <label>
                  {t("features.columnName")}{" "}
                  <input
                    required
                    aria-label={t("features.columnValueName", { value0: index + 1 })}
                    maxLength={256}
                    value={field.label}
                    onChange={(event) => update({ label: event.target.value })}
                  />
                </label>
                <label>
                  {t("devices.type")}{" "}
                  <select
                    aria-label={t("features.columnValueType", { value0: index + 1 })}
                    value={field.type}
                    onChange={(event) => {
                      const type = event.target.value;
                      update({
                        type,
                        indexed: type !== "INTERVAL" && type !== "POINT" && field.indexed,
                        businessKey: businessKeyTypes.includes(type) && field.businessKey,
                      });
                    }}
                  >
                    {types.map((type) => (
                      <option key={type} value={type}>
                        {typeLabels[type] ?? type}
                      </option>
                    ))}
                  </select>
                </label>
                {field.type === "REF" ? (
                  <label>
                    {t("features.referenceTarget")}{" "}
                    <select
                      required
                      value={
                        field.reference?.kind === "RESOURCE"
                          ? "resource:" + field.reference.resourceKind
                          : field.reference?.kind === "DATASET"
                            ? "table:" + field.reference.datasetId
                            : field.reference?.kind === "SELF"
                              ? "self"
                              : ""
                      }
                      onChange={(event) => {
                        const value = event.target.value;
                        update({
                          reference:
                            value === "self"
                              ? { kind: "SELF" }
                              : value.startsWith("resource:")
                                ? { kind: "RESOURCE", resourceKind: value.slice(9) }
                                : value.startsWith("table:")
                                  ? { kind: "DATASET", datasetId: value.slice(6) }
                                  : undefined,
                        });
                      }}
                    >
                      <option value="">{t("features.selectTarget")}</option>
                      <optgroup label={t("features.tables")}>
                        <option value="self">{t("features.thisTable")}</option>
                        {tables.map((table) => (
                          <option key={table.id} value={"table:" + table.id}>
                            {table.label}
                          </option>
                        ))}
                      </optgroup>
                      <optgroup label={t("features.resources")}>
                        {resourceKinds.map((kind) => (
                          <option key={kind} value={"resource:" + kind}>
                            {kind.toLowerCase().replace(/_/g, " ")}
                          </option>
                        ))}
                      </optgroup>
                    </select>
                  </label>
                ) : null}
                {field.type === "ENUM" ? (
                  <label>
                    {t("features.allowedValuesOnePerLine")}
                    <textarea
                      required
                      value={field.choices ?? ""}
                      onChange={(event) => update({ choices: event.target.value })}
                    />
                    {field.choices && choiceError(field.choices) ? (
                      <small>{choiceError(field.choices)}</small>
                    ) : null}
                  </label>
                ) : null}
                {["INT64", "DECIMAL"].includes(field.type) ? (
                  <label>
                    {t("devices.unit")}{" "}
                    <input
                      required
                      aria-label={t("features.columnValueUnit", { value0: index + 1 })}
                      value={field.unit}
                      onChange={(event) => update({ unit: event.target.value })}
                    />
                  </label>
                ) : null}
                <label>
                  <input
                    type="checkbox"
                    disabled={!businessKeyTypes.includes(field.type)}
                    checked={field.businessKey}
                    onChange={(event) =>
                      update({
                        businessKey: event.target.checked,
                        nullable: event.target.checked ? false : field.nullable,
                      })
                    }
                  />{" "}
                  {t("features.uniqueKeyComponent")}
                </label>
                <label>
                  <input
                    type="checkbox"
                    disabled={field.businessKey}
                    checked={field.nullable}
                    onChange={(event) => update({ nullable: event.target.checked })}
                  />{" "}
                  {t("features.allowEmptyValues")}
                </label>
                <label>
                  <input
                    type="checkbox"
                    disabled={complex}
                    checked={field.indexed}
                    onChange={(event) => update({ indexed: event.target.checked })}
                  />{" "}
                  {t("features.enableIndexedFiltering")}
                </label>
                <button
                  className="ghost-button"
                  type="button"
                  disabled={draft.fields.length === 1}
                  onClick={() =>
                    setDraft({
                      ...draft,
                      fields: draft.fields.filter((item) => item.key !== field.key),
                    })
                  }
                >
                  <Trans i18nKey="features.removeColumn2" values={{ value0: index + 1 }} />
                </button>
              </section>
            );
          })}
        </div>
        <p className="muted">{t("features.textUpTo120CharactersDecimal18DigitsUpTo")}</p>
        <button
          type="button"
          className="ghost-button"
          disabled={draft.fields.length >= 64}
          onClick={() => {
            setDraft({ ...draft, fields: [...draft.fields, newField(`field${sequence}`)] });
            setSequence(sequence + 1);
          }}
        >
          {t("features.addColumn")}
        </button>
        <label>
          <input
            type="checkbox"
            checked={draft.history}
            onChange={(event) => setDraft({ ...draft, history: event.target.checked })}
          />{" "}
          {t("features.keepRowRevisions")}
        </label>
        {draft.history ? (
          <p className="muted">{t("features.earlierVersionsWillAppearInTableHistory")}</p>
        ) : null}
        <div className="action-row">
          <button type="submit" className="primary-button" disabled={invalidChoices}>
            {t("features.reviewTable")}
          </button>
          <button type="button" className="ghost-button" onClick={onCancel}>
            {t("components.cancel")}
          </button>
        </div>
      </fieldset>
    </form>
  );
}

function choiceError(input?: string): string | undefined {
  const values = enumChoices(input);
  if (values.length < 1 || values.length > 64)
    return t("features.enterBetween1And64Valuesundefined");
  if (values.some((value) => Array.from(value).length > 256))
    return t("features.eachValueCanContainUpTo256Charactersundefined");
  if (new Set(values).size !== values.length) return t("features.enterEachValueOnlyOnceundefined");
}
