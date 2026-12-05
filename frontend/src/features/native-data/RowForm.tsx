import { NATIVE_REFERENCE_INPUT_PATTERN } from "./nativeCellDraft";
import { NATIVE_INSTANT_PATTERN, DIMENSIONLESS_UNIT } from "./nativeLiteralContract";
import {
  NativeCellMode,
  nativeCellModeSchema,
  nativeBooleanTokenSchema,
  NativeBooleanToken,
} from "./nativeCellDraft";
import { NativeFieldKind } from "./nativeFieldContract";
import { RowMutationOperation } from "./nativeRowMutationContract";
import { ReferenceTargetKind, ReferenceResourceKind } from "./nativeReferenceContract";
import { BrowsableResource } from "./NativeResourcePicker";
import { Trans, useTranslation } from "react-i18next";
import { useState, type FormEvent } from "react";
import type { Dataset, Row } from "./nativeDataApi";
import { displayLiteral, type CellDraft } from "./nativeDocuments";
import { NativeReferencePicker } from "./NativeReferencePicker";
import { NativePointEditor } from "./NativePointEditor";
import { NativeCircleBrowser } from "./NativeCircleBrowser";
import { NativeResourcePicker } from "./NativeResourcePicker";
import { isDeviceResource, NativeDeviceResourcePicker } from "./NativeDeviceResourcePicker";

export function RowForm({
  dataset,
  row,
  operation,
  busy,
  browseOwnedReferences = false,
  onPrepare,
  onCancel,
}: {
  dataset: Dataset;
  row?: Row;
  operation: RowMutationOperation;
  busy: boolean;
  browseOwnedReferences?: boolean;
  onPrepare: (cells: Record<string, CellDraft>) => void;
  onCancel: () => void;
}) {
  const { t } = useTranslation();
  const [cells, setCells] = useState<Record<string, CellDraft>>(() =>
    Object.fromEntries(
      dataset.definition.fields.map((field) => [
        field.id,
        {
          mode: row || field.nullable ? NativeCellMode.UNCHANGED : NativeCellMode.VALUE,
          value: field.type === NativeFieldKind.BOOLEAN ? NativeBooleanToken.false : "",
        },
      ]),
    ),
  );
  const deleting = operation === RowMutationOperation.DELETE;
  const changed =
    operation !== RowMutationOperation.UPDATE ||
    dataset.definition.fields.some(
      (field) =>
        !dataset.definition.keyFieldIds.includes(field.id) &&
        cells[field.id].mode !== NativeCellMode.UNCHANGED,
    );
  function submit(event: FormEvent) {
    event.preventDefault();
    onPrepare(cells);
  }
  return (
    <form className="panel native-editor" onSubmit={submit}>
      <h2>
        {deleting ? t("features.deleteRow") : row ? t("features.editRow") : t("features.addRow")}
      </h2>
      {row ? (
        <p>
          <Trans
            i18nKey="features.rowVersion2"
            values={{
              value0: row.recordVersion,
              value1: deleting
                ? t("features.theRowWillBeRemovedAfterConfirmation")
                : t("features.unchangedFieldsRetainTheirCurrentValues"),
            }}
          />
        </p>
      ) : null}
      <fieldset disabled={busy}>
        {dataset.definition.fields.map((field) => {
          const locked =
            deleting || Boolean(row && dataset.definition.keyFieldIds.includes(field.id));
          const cell = cells[field.id];
          const resource =
            field.target?.kind === ReferenceTargetKind.RESOURCE ? field.target.resourceKind : null;
          const browse =
            browseOwnedReferences &&
            !locked &&
            cell.mode === NativeCellMode.VALUE &&
            field.type === NativeFieldKind.REF;
          const update = (patch: Partial<CellDraft>) =>
            setCells({ ...cells, [field.id]: { ...cell, ...patch } });
          return (
            <div className="native-field" key={field.id}>
              <label>
                {field.label}
                {field.unit && field.unit !== DIMENSIONLESS_UNIT ? ` (${field.unit})` : ""}
                {locked ? (
                  <output>
                    {displayLiteral(row?.values[field.id])}{" "}
                    {deleting ? "" : t("features.keyUnchanged")}
                  </output>
                ) : (
                  <>
                    <select
                      aria-label={t("nativeEditor.fieldAction", { field: field.label })}
                      value={cell.mode}
                      onChange={(event) => {
                        const mode = nativeCellModeSchema.safeParse(event.target.value);
                        if (mode.success) update({ mode: mode.data });
                      }}
                    >
                      {row || field.nullable ? (
                        <option value={NativeCellMode.UNCHANGED}>
                          {row ? t("features.unchanged") : t("features.omit")}
                        </option>
                      ) : null}
                      <option value={NativeCellMode.VALUE}>{t("features.setValue")}</option>
                      {field.nullable ? (
                        <option value={NativeCellMode.NULL}>{t("features.clearToEmpty")}</option>
                      ) : null}
                    </select>
                    {cell.mode === NativeCellMode.VALUE ? (
                      field.type === NativeFieldKind.INTERVAL ? (
                        <>
                          <input
                            aria-label={t("nativeEditor.fieldStartUtc", { field: field.label })}
                            required
                            pattern={NATIVE_INSTANT_PATTERN.source}
                            placeholder={t("features.start20261103t120000z")}
                            value={cell.value}
                            onChange={(event) => update({ value: event.target.value })}
                          />
                          <input
                            aria-label={t("features.valueEndUtcOptional", { value0: field.label })}
                            pattern={NATIVE_INSTANT_PATTERN.source}
                            placeholder={t("features.endOptional")}
                            value={cell.secondary ?? ""}
                            onChange={(event) => update({ secondary: event.target.value })}
                          />
                        </>
                      ) : field.type === NativeFieldKind.POINT ? null : field.type ===
                          NativeFieldKind.BOOLEAN || field.type === NativeFieldKind.ENUM ? (
                        <select
                          required
                          aria-label={t("nativeEditor.fieldValue", { field: field.label })}
                          value={cell.value}
                          onChange={(event) => update({ value: event.target.value })}
                        >
                          {field.type === NativeFieldKind.ENUM ? (
                            <option value="">{t("features.selectValue")}</option>
                          ) : null}
                          {(field.type === NativeFieldKind.BOOLEAN
                            ? nativeBooleanTokenSchema.options
                            : (field.values ?? [])
                          ).map((value) => (
                            <option key={value} value={value}>
                              {field.type === NativeFieldKind.BOOLEAN
                                ? value === NativeBooleanToken.true
                                  ? t("features.true")
                                  : t("features.false")
                                : value}
                            </option>
                          ))}
                        </select>
                      ) : (
                        <input
                          aria-label={t("nativeEditor.fieldValue", { field: field.label })}
                          required={field.type !== NativeFieldKind.TEXT}
                          type={field.type === NativeFieldKind.DATE ? "date" : "text"}
                          pattern={
                            field.type === NativeFieldKind.REF
                              ? NATIVE_REFERENCE_INPUT_PATTERN
                              : undefined
                          }
                          placeholder={
                            field.type === NativeFieldKind.INSTANT
                              ? t("nativeEditor.instantExample")
                              : field.type === NativeFieldKind.REF
                                ? t("features.resourceOrRowUuid")
                                : undefined
                          }
                          value={cell.value}
                          onChange={(event) => update({ value: event.target.value })}
                        />
                      )
                    ) : null}
                  </>
                )}
              </label>
              {!locked &&
              cell.mode === NativeCellMode.VALUE &&
              field.type === NativeFieldKind.POINT ? (
                <NativePointEditor label={field.label} cell={cell} onChange={update} />
              ) : null}
              {browse && field.target?.kind === ReferenceTargetKind.DATASET ? (
                <NativeReferencePicker
                  key={field.target.datasetId}
                  datasetId={field.target.datasetId}
                  fieldLabel={field.label}
                  onSelect={(value) => update({ value })}
                />
              ) : null}
              {browse && resource === ReferenceResourceKind.SPATIAL_FEATURE ? (
                <NativeCircleBrowser onSelect={(circle) => update({ value: circle.id })} />
              ) : null}
              {browse &&
              (resource === BrowsableResource.DEVICE || resource === BrowsableResource.LOCATION) ? (
                <NativeResourcePicker
                  kind={resource}
                  field={field.label}
                  onSelect={(value) => update({ value })}
                />
              ) : null}
              {browse && isDeviceResource(resource) ? (
                <NativeDeviceResourcePicker
                  key={resource}
                  kind={resource}
                  onSelect={(value) => update({ value })}
                />
              ) : null}
              {row && !deleting && !locked ? (
                <small>
                  <Trans
                    i18nKey="features.current2"
                    values={{ value0: displayLiteral(row.values[field.id]) }}
                  />
                </small>
              ) : null}
            </div>
          );
        })}
        <div className="action-row">
          <button type="submit" className="primary-button" disabled={!changed}>
            <Trans
              i18nKey="features.review4"
              values={{ value0: deleting ? t("nativeEditor.deletion") : t("nativeEditor.row") }}
            />
          </button>
          <button className="ghost-button" type="button" onClick={onCancel}>
            {t("components.cancel")}
          </button>
        </div>
      </fieldset>
    </form>
  );
}
