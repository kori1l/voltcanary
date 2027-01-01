import { NativeFieldKind } from "./nativeFieldKind";
import { RowMutationOperation } from "./nativeRowMutationContract";
import { NativeAccessAction } from "./nativeSharingContract";
import { QueryCompleteness } from "./nativeQueryContract";
import { useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { useSearchParams } from "react-router-dom";
import {
  nativeDataApi,
  type Dataset,
  type Page,
  type Row,
  type RowFilter,
  type SharedDescription,
  type SharedTable,
} from "./nativeDataApi";
import { displayLiteral, editableTypes, mutationDocument, type CellDraft } from "./nativeDocuments";
import { RowForm } from "./RowForm";
import { NativeHistoryPane } from "./NativeHistoryPane";
import { NativeTemporalPane } from "./NativeTemporalPane";
import { NativeRowFilter } from "./NativeRowFilter";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { reviewParams } from "./NativeSharedPane";

export const INITIAL_RELOAD_REVISION = 0;

export const RELOAD_REVISION_STEP = 1;

const NO_WRITABLE_FIELDS = 0;

export function SharedRecords({ workspace, table }: { workspace: string; table: SharedTable }) {
  const { t } = useTranslation();
  const [, setParams] = useSearchParams();
  const shared = useMemo(() => ({ workspace, table }), [workspace, table]);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [temporalOpen, setTemporalOpen] = useState(false);
  const [result, setResult] = useState<{ description: SharedDescription; page: Page } | null>(null);
  const [filterDescription, setFilterDescription] = useState<SharedDescription | null>(null);
  const [filter, setFilter] = useState<RowFilter | null>(null);
  const [cursor, setCursor] = useState<string | null>(null);
  const [reload, setReload] = useState(INITIAL_RELOAD_REVISION);
  const [error, setError] = useState<string | null>(null);
  const [editor, setEditor] = useState<{
    operation: RowMutationOperation;
    row?: Row;
  } | null>(null);
  const [busy, setBusy] = useState(false);
  useTriggeredEffect([reload], [workspace, table, cursor, filter], () => {
    const controller = new AbortController();
    setResult(null);
    setError(null);
    void nativeDataApi
      .describeShared(workspace, table, controller.signal)
      .then(async (description) => {
        if (controller.signal.aborted) return;
        setFilterDescription(description);
        const page = await nativeDataApi.queryShared(
          workspace,
          table,
          description,
          cursor,
          controller.signal,
          filter,
        );
        if (!controller.signal.aborted) setResult({ description, page });
      })
      .catch((failure: Error) => {
        if (controller.signal.aborted) return;
        setError(failure.message);
        setFilterDescription(null);
      });
    return () => controller.abort();
  });

  const description = result?.description;
  const actions = description?.keysVisible ? description.policy.actions : [];
  const keys = description?.keyFieldIds ?? [];
  const writable =
    description?.fields.filter((field) => description.policy.writeFieldIds.includes(field.id)) ??
    [];
  const insertable =
    actions.includes(NativeAccessAction.INSERT) &&
    writable.length > NO_WRITABLE_FIELDS &&
    writable.every((field) => editableTypes.includes(field.type));
  const updatable =
    actions.includes(NativeAccessAction.UPDATE) &&
    writable.some((field) => !keys.includes(field.id) && editableTypes.includes(field.type));
  const deletable = actions.includes(NativeAccessAction.DELETE);
  const dataset: Dataset | null =
    description && result
      ? {
          id: table.datasetId,
          generation: description.generation,
          dataVersion: result.page.readManifest.dataVersion,
          schemaRevision: description.schemaRevision,
          liveQueryReady: true,
          definition: {
            label: description.label,
            fields: description.fields,
            keyFieldIds: keys,
            systemFields: { recordIdFieldId: description.recordIdFieldId },
          },
        }
      : null;
  const editorDataset =
    dataset && editor
      ? {
          ...dataset,
          definition: {
            ...dataset.definition,
            fields: dataset.definition.fields.filter(
              (field) =>
                keys.includes(field.id) ||
                (editor.operation !== RowMutationOperation.DELETE &&
                  description?.policy.writeFieldIds.includes(field.id) &&
                  editableTypes.includes(field.type)),
            ),
          },
        }
      : null;

  async function prepare(cells: Record<string, CellDraft>) {
    if (!editor || !editorDataset || busy) return;
    setBusy(true);
    setError(null);
    let reservationId: string | null = null;
    try {
      const key = crypto.randomUUID();
      const reserved = await nativeDataApi.reserveSharedRow(
        workspace,
        table,
        editorDataset.schemaRevision,
        key,
      );
      reservationId = reserved.reviewId;
      const document = mutationDocument(
        editorDataset,
        reserved,
        key,
        editor.operation,
        cells,
        editor.row,
      );
      await nativeDataApi.prepareSharedRow(workspace, table, reserved.reviewId, document);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : t("nativeSharing.invalidResponse"));
    } finally {
      setBusy(false);
      if (reservationId) {
        const reviewId = reservationId;
        setParams(
          (current) => {
            const next = new URLSearchParams(current);
            const selectors = [
              reviewId,
              workspace,
              table.accountId,
              table.datasetId,
              table.grantId,
            ];
            reviewParams.forEach((name, index) => next.set(name, selectors[index]));
            return next;
          },
          { replace: true },
        );
      }
    }
  }

  return (
    <>
      <div className="action-row">
        <button
          type="button"
          className="ghost-button"
          disabled={Boolean(editor)}
          onClick={() => {
            setCursor(null);
            setReload((value) => value + RELOAD_REVISION_STEP);
          }}
        >
          {t("features.refreshSharedRecords")}
        </button>
        {insertable ? (
          <button
            type="button"
            className="primary-button"
            disabled={Boolean(editor)}
            onClick={() => setEditor({ operation: RowMutationOperation.INSERT })}
          >
            {t("features.addSharedRow")}
          </button>
        ) : null}
        {description?.policy.actions.includes(NativeAccessAction.HISTORY) ? (
          <button
            type="button"
            className="ghost-button"
            aria-expanded={historyOpen}
            onClick={() => setHistoryOpen((open) => !open)}
          >
            {t("features.tableHistory")}
          </button>
        ) : null}
        {description?.fields.some((field) => field.type === NativeFieldKind.INTERVAL) ? (
          <button
            type="button"
            className="ghost-button"
            aria-expanded={temporalOpen}
            onClick={() => setTemporalOpen((open) => !open)}
          >
            {t("features.findByEventTime")}
          </button>
        ) : null}
      </div>
      {error ? <p role="alert">{error}</p> : null}
      {filterDescription || filter ? (
        <NativeRowFilter
          fields={filterDescription?.fields ?? []}
          indexes={filterDescription?.readyIndexedFields}
          capabilities={filterDescription?.queryCapabilities}
          active={filter}
          busy={Boolean(editor) || (!result && !error)}
          onFilter={(next) => {
            setCursor(null);
            setFilter(next);
          }}
        />
      ) : null}
      {!result && !error ? <p role="status">{t("features.loadingSharedRecords")}</p> : null}
      {result ? (
        <>
          {result.page.rows.length ? (
            <div className="native-table-scroll">
              <table>
                <thead>
                  <tr>
                    {result.description.fields.map((field) => (
                      <th key={field.id} scope="col">
                        {field.label}
                      </th>
                    ))}
                    {updatable || deletable ? <th scope="col">{t("features.actions")}</th> : null}
                  </tr>
                </thead>
                <tbody>
                  {result.page.rows.map((row) => (
                    <tr key={row.recordId}>
                      {result.description.fields.map((field) => (
                        <td key={field.id}>{displayLiteral(row.values[field.id])}</td>
                      ))}
                      {updatable || deletable ? (
                        <td className="action-row">
                          {updatable ? (
                            <button
                              type="button"
                              className="ghost-button"
                              disabled={Boolean(editor)}
                              onClick={() =>
                                setEditor({ operation: RowMutationOperation.UPDATE, row })
                              }
                            >
                              {t("features.edit")}
                            </button>
                          ) : null}
                          {deletable ? (
                            <button
                              type="button"
                              className="ghost-button"
                              disabled={Boolean(editor)}
                              onClick={() =>
                                setEditor({ operation: RowMutationOperation.DELETE, row })
                              }
                            >
                              {t("devices.delete")}
                            </button>
                          ) : null}
                        </td>
                      ) : null}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <p>{t("features.noSharedRecordsOnThisPage")}</p>
          )}
          {result.page.completeness === QueryCompleteness.UNKNOWN ? (
            <p role="status">{t("features.recordsChangedWhilePagingRefreshToStartAgain")}</p>
          ) : null}
          {result.page.nextCursor ? (
            <button
              type="button"
              className="ghost-button"
              disabled={Boolean(editor)}
              onClick={() => setCursor(result.page.nextCursor)}
            >
              {t("features.nextSharedPage")}
            </button>
          ) : null}
        </>
      ) : null}
      {editor && editorDataset ? (
        <RowForm
          dataset={editorDataset}
          {...editor}
          busy={busy}
          onPrepare={(cells) => void prepare(cells)}
          onCancel={() => setEditor(null)}
        />
      ) : null}
      {historyOpen && description?.policy.actions.includes(NativeAccessAction.HISTORY) ? (
        <NativeHistoryPane id={table.datasetId} shared={shared} />
      ) : null}
      {temporalOpen && dataset ? <NativeTemporalPane dataset={dataset} shared={shared} /> : null}
    </>
  );
}
