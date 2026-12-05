import {
  numericFieldTypes,
  NativeFieldKind,
  nativeFieldKindSchema,
  nativeFieldLimits,
} from "./nativeFieldContract";
import {
  DraftReferenceKind,
  ReferenceTargetKind,
  referenceSelection,
  parseReferenceSelection,
  referenceResourceLabels,
  type ReferenceResourceKind,
} from "./nativeReferenceContract";
import { t } from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState, type FormEvent } from "react";
import {
  businessKeyTypes,
  enumChoices,
  newField,
  fieldTypeLabel,
  type CollectionDraft,
} from "./nativeDocuments";
import type { Summary } from "./nativeDataApi";

const MAX_LABEL_CHARACTERS = nativeFieldLimits.labelCharacters;
const MAX_COLLECTION_FIELDS = nativeFieldLimits.collectionFields;
const MAX_ENUM_CHOICES = nativeFieldLimits.enumChoices;
const MAX_ENUM_CHOICE_CHARACTERS = nativeFieldLimits.enumChoiceCharacters;

export function CollectionForm({
  busy,
  types,
  tables,
  resourceKinds,
  onPrepare,
  onCancel,
}: {
  busy: boolean;
  types: NativeFieldKind[];
  tables: Summary[];
  resourceKinds: ReferenceResourceKind[];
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
    (field) => field.type === NativeFieldKind.ENUM && choiceError(field.choices),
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
            maxLength={MAX_LABEL_CHARACTERS}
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
            const complex =
              field.type === NativeFieldKind.INTERVAL || field.type === NativeFieldKind.POINT;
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
                    maxLength={MAX_LABEL_CHARACTERS}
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
                      const selected = nativeFieldKindSchema.safeParse(event.target.value);
                      if (!selected.success) return;
                      const type = selected.data;
                      update({
                        type,
                        indexed:
                          type !== NativeFieldKind.INTERVAL &&
                          type !== NativeFieldKind.POINT &&
                          field.indexed,
                        businessKey: businessKeyTypes.includes(type) && field.businessKey,
                      });
                    }}
                  >
                    {types.map((type) => (
                      <option key={type} value={type}>
                        {fieldTypeLabel(type)}
                      </option>
                    ))}
                  </select>
                </label>
                {field.type === NativeFieldKind.REF ? (
                  <label>
                    {t("features.referenceTarget")}{" "}
                    <select
                      required
                      value={referenceSelection(field.reference)}
                      onChange={(event) =>
                        update({ reference: parseReferenceSelection(event.target.value) })
                      }
                    >
                      <option value="">{t("features.selectTarget")}</option>
                      <optgroup label={t("features.tables")}>
                        <option value={referenceSelection({ kind: DraftReferenceKind.SELF })}>
                          {t("features.thisTable")}
                        </option>
                        {tables.map((table) => (
                          <option
                            key={table.id}
                            value={referenceSelection({
                              kind: ReferenceTargetKind.DATASET,
                              datasetId: table.id,
                            })}
                          >
                            {table.label}
                          </option>
                        ))}
                      </optgroup>
                      <optgroup label={t("features.resources")}>
                        {resourceKinds.map((kind) => (
                          <option
                            key={kind}
                            value={referenceSelection({
                              kind: ReferenceTargetKind.RESOURCE,
                              resourceKind: kind,
                            })}
                          >
                            {t(referenceResourceLabels[kind])}
                          </option>
                        ))}
                      </optgroup>
                    </select>
                  </label>
                ) : null}
                {field.type === NativeFieldKind.ENUM ? (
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
                {numericFieldTypes.includes(field.type) ? (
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
          disabled={draft.fields.length >= MAX_COLLECTION_FIELDS}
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
  if (values.length < 1 || values.length > MAX_ENUM_CHOICES)
    return t("features.enterBetween1And64Valuesundefined");
  if (values.some((value) => Array.from(value).length > MAX_ENUM_CHOICE_CHARACTERS))
    return t("features.eachValueCanContainUpTo256Charactersundefined");
  if (new Set(values).size !== values.length) return t("features.enterEachValueOnlyOnceundefined");
}
