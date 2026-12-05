import { NativeFieldKind } from "./nativeFieldKind";
import { nativeReviewStatusLabels } from "./nativeReviewContract";
import { RowMutationOperation } from "./nativeRowMutationContract";
import { NativeAccessAction } from "./nativeSharingContract";
import { QueryCompleteness } from "./nativeQueryContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useMemo, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { listWorkspaces, type Workspace } from "../workspaces/workspacesApi";
import {
  nativeDataApi,
  type Dataset,
  type Page,
  type Review,
  type Row,
  type RowFilter,
  type SharedDescription,
  type SharedTable,
} from "./nativeDataApi";
import { displayLiteral, editableTypes, mutationDocument, type CellDraft } from "./nativeDocuments";
import { RowForm } from "./RowForm";
import { NativeReviewPanel } from "./NativeReviewPanel";
import { NativeHistoryPane } from "./NativeHistoryPane";
import { NativeTemporalPane } from "./NativeTemporalPane";
import { NativeRowFilter } from "./NativeRowFilter";

const INITIAL_RELOAD_REVISION = 0;
const RELOAD_REVISION_STEP = 1;
const NO_WRITABLE_FIELDS = 0;

const reviewParams = [
  "sharedReview",
  "sharedWorkspace",
  "sharedAccount",
  "sharedDataset",
  "sharedGrant",
] as const;

export function NativeSharedPane() {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const [savedReview, savedWorkspace, savedAccount, savedDataset, savedGrant] = reviewParams.map(
    (key) => params.get(key),
  );
  const [workspaces, setWorkspaces] = useState<Workspace[]>([]);
  const [workspace, setWorkspace] = useState("");
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    void listWorkspaces(controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setWorkspaces(result);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      });
    return () => controller.abort();
  }, []);
  function closeSaved() {
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        reviewParams.forEach((key) => next.delete(key));
        return next;
      },
      { replace: true },
    );
  }
  return (
    <section className="panel form-stack" aria-label={t("features.sharedTables")}>
      <h2>{t("features.sharedTables")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {savedReview ? (
        savedWorkspace && savedAccount && savedDataset && savedGrant ? (
          <SavedSharedReview
            key={[savedReview, savedWorkspace, savedAccount, savedDataset, savedGrant].join(":")}
            workspace={savedWorkspace}
            account={savedAccount}
            dataset={savedDataset}
            grant={savedGrant}
            reviewId={savedReview}
            onClose={closeSaved}
          />
        ) : (
          <>
            <p role="alert">{t("features.theSavedReviewLinkIsIncomplete")}</p>
            <button type="button" onClick={closeSaved}>
              {t("features.backToSharedTables")}
            </button>
          </>
        )
      ) : (
        <>
          <label>
            {t("features.workspace")}{" "}
            <select value={workspace} onChange={(event) => setWorkspace(event.target.value)}>
              <option value="">{t("features.selectWorkspace")}</option>
              {workspaces.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </select>
          </label>
          {workspace ? <SharedWorkspace key={workspace} workspace={workspace} /> : null}
        </>
      )}
    </section>
  );
}

function SavedSharedReview({
  workspace,
  account,
  dataset,
  grant,
  reviewId,
  onClose,
}: {
  workspace: string;
  account: string;
  dataset: string;
  grant: string;
  reviewId: string;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const [saved, setSaved] = useState<{ review: Review; dataset: Dataset } | null>(null);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reload, setReload] = useState(INITIAL_RELOAD_REVISION);
  const table = { accountId: account, datasetId: dataset, grantId: grant, label: "" };
  useEffect(() => {
    const controller = new AbortController();
    const context = { accountId: account, datasetId: dataset, grantId: grant, label: "" };
    setError(null);
    setBusy(true);
    setSaved(null);
    void Promise.all([
      nativeDataApi.describeShared(workspace, context, controller.signal),
      nativeDataApi.inspectSharedRow(workspace, context, reviewId, controller.signal),
    ])
      .then(([description, review]) => {
        if (controller.signal.aborted) return;
        setSaved({
          review,
          dataset: {
            id: dataset,
            generation: description.generation,
            dataVersion: description.dataVersion,
            schemaRevision: description.schemaRevision,
            liveQueryReady: true,
            definition: {
              label: description.label,
              fields: description.fields,
              keyFieldIds: description.keyFieldIds ?? [],
              systemFields: { recordIdFieldId: description.recordIdFieldId },
            },
          },
        });
        setUncertain(false);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setBusy(false);
      });
    return () => controller.abort();
  }, [workspace, account, dataset, grant, reviewId, reload]);

  async function apply() {
    const key = saved?.review.typedDiff?.idempotencyKey;
    if (!saved || busy || typeof key !== "string") return;
    setBusy(true);
    setUncertain(true);
    setError(null);
    try {
      const review = await nativeDataApi.applySharedRow(workspace, table, saved.review, key);
      setSaved({ ...saved, review });
      setUncertain(false);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : t("nativeSharing.invalidResponse"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      {error ? <p role="alert">{error}</p> : null}
      {saved ? (
        saved.review.typedDiff?.operation ? (
          <NativeReviewPanel
            review={saved.review}
            scopedDataset={saved.dataset}
            busy={busy}
            uncertain={uncertain}
            onApply={() => void apply()}
            onInspect={() => setReload((value) => value + RELOAD_REVISION_STEP)}
            onClose={onClose}
          />
        ) : (
          <>
            <p role="status">
              <Trans
                i18nKey="features.reviewStatusTheRowChangeHasNoPreparedDocument"
                values={{ value0: t(nativeReviewStatusLabels[saved.review.status]) }}
              />
            </p>
            <button
              type="button"
              className="ghost-button"
              onClick={() => setReload((value) => value + RELOAD_REVISION_STEP)}
            >
              {t("features.checkSavedOutcome")}
            </button>
            <button type="button" className="ghost-button" onClick={onClose}>
              {t("features.backToSharedTables")}
            </button>
          </>
        )
      ) : busy ? (
        <p role="status">{t("features.loadingSavedSharedReview")}</p>
      ) : null}
      {error || (!saved && !busy) ? (
        <div className="action-row">
          <button
            type="button"
            className="ghost-button"
            disabled={busy}
            onClick={() => setReload((value) => value + RELOAD_REVISION_STEP)}
          >
            {t("features.retryInspection")}
          </button>
          <button type="button" className="ghost-button" disabled={busy} onClick={onClose}>
            {t("features.backToSharedTables")}
          </button>
        </div>
      ) : null}
    </>
  );
}

function SharedWorkspace({ workspace }: { workspace: string }) {
  const { t } = useTranslation();
  const [tables, setTables] = useState<SharedTable[]>([]);
  const [selected, setSelected] = useState("");
  const [after, setAfter] = useState<string | null>(null);
  const [next, setNext] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    void nativeDataApi
      .sharedTables(workspace, after, controller.signal)
      .then((result) => {
        if (controller.signal.aborted) return;
        setTables((current) => (after ? [...current, ...result.items] : result.items));
        setNext(result.nextAfterGrant);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [workspace, after]);
  const table = tables.find((item) => item.grantId === selected);
  return (
    <>
      {error ? <p role="alert">{error}</p> : null}
      {loading ? <p role="status">{t("features.loadingSharedTables")}</p> : null}
      {!loading && !error && !tables.length ? (
        <p>{t("features.noSharedTablesInThisWorkspace")}</p>
      ) : null}
      {tables.length ? (
        <label>
          {t("features.table")}{" "}
          <select value={selected} onChange={(event) => setSelected(event.target.value)}>
            <option value="">{t("features.selectSharedTable")}</option>
            {tables.map((item) => (
              <option key={item.grantId} value={item.grantId}>
                {item.label}
              </option>
            ))}
          </select>
        </label>
      ) : null}
      {next ? (
        <button
          type="button"
          className="ghost-button"
          disabled={loading || next === after}
          onClick={() => setAfter(next)}
        >
          {t("features.loadMoreTables")}
        </button>
      ) : null}
      {table ? <SharedRecords key={table.grantId} workspace={workspace} table={table} /> : null}
    </>
  );
}

function SharedRecords({ workspace, table }: { workspace: string; table: SharedTable }) {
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
  useEffect(() => {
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
  }, [workspace, table, cursor, reload, filter]);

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
