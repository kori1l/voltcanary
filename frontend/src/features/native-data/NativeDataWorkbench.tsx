import { NativeFieldKind } from "./nativeFieldKind";
import { NativeReviewStatus } from "./nativeReviewContract";
import { isOneOf } from "../../shared/valueMembership";
import { useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { nativeDataApi, type Language, type Review, type Summary } from "./nativeDataApi";
import {
  collectionDocument,
  mutationDocument,
  publishedCreationTypes,
  publishedReferenceKinds,
  type CollectionDraft,
} from "./nativeDocuments";
import { CollectionForm } from "./CollectionForm";
import { NativeTablePane, type RowIntent } from "./NativeTablePane";
import { NativeReviewPanel } from "./NativeReviewPanel";
import { NativeArchivePane } from "./NativeArchivePane";
import { NativeSharedPane } from "./NativeSharedPane";
import { ConfigurableRuleWorkbench } from "./ConfigurableRuleWorkbench";
import { NativeCircleEditor } from "./NativeCircleEditor";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import "./nativeData.css";

export function NativeDataWorkbench() {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const selected = params.get("datasetId") ?? "";
  const reviewId = params.get("reviewId");
  const sharedReview = params.has("sharedReview");
  const [tables, setTables] = useState<Summary[]>([]);
  const [language, setLanguage] = useState<Language | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [reload, setReload] = useState(0);
  const [creating, setCreating] = useState(false);
  const [showArchive, setShowArchive] = useState(false);
  const [showShared, setShowShared] = useState(false);
  const [circlePanel, setCirclePanel] = useState<"closed" | "open" | "hidden">("closed");
  const showRules = params.get("panel") === "rules";
  const [activationOpen, setActivationOpen] = useState(false);
  const [rowEditing, setRowEditing] = useState(false);
  const [review, setReview] = useState<Review | null>(null);
  const [applyKey, setApplyKey] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [inspectRetry, setInspectRetry] = useState(0);
  const localReview = useRef<string | null>(null);
  useTriggeredEffect([reload], [], () => {
    const controller = new AbortController();
    setLoaded(false);
    void Promise.all([
      nativeDataApi.list(controller.signal),
      nativeDataApi.language(controller.signal),
    ])
      .then(([tables, language]) => {
        if (!controller.signal.aborted) {
          setTables(tables);
          setLanguage(language);
          setLoaded(true);
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted) setError(error.message);
      });
    return () => controller.abort();
  });
  useTriggeredEffect([inspectRetry], [reviewId], () => {
    if (!reviewId) {
      setReview(null);
      setUncertain(false);
      return;
    }
    if (localReview.current === reviewId) return;
    const controller = new AbortController();
    setReview(null);
    setApplyKey(null);
    setError(null);
    void nativeDataApi
      .inspect(reviewId, controller.signal)
      .then((result) => {
        if (controller.signal.aborted) return;
        setReview(result);
        if (result.status === NativeReviewStatus.PREPARED)
          setApplyKey(
            typeof result.typedDiff?.idempotencyKey === "string"
              ? result.typedDiff.idempotencyKey
              : crypto.randomUUID(),
          );
      })
      .catch((error) => {
        if (!controller.signal.aborted) setError(error.message);
      });
    return () => controller.abort();
  });
  function remember(result: Review, key: string) {
    localReview.current = result.reviewId;
    setReview(result);
    setApplyKey(key);
    setUncertain(false);
    setParams((current) => {
      const next = new URLSearchParams(current);
      next.set("reviewId", result.reviewId);
      return next;
    });
  }
  async function prepareCollection(draft: CollectionDraft) {
    setBusy(true);
    setError(null);
    try {
      const key = crypto.randomUUID();
      const reserved = await nativeDataApi.reserveCollection(
        draft.fields.map((field) => field.key),
        key,
      );
      remember(reserved, key);
      const prepared = await nativeDataApi.prepareCollection(
        reserved.reviewId,
        collectionDocument(draft, reserved),
      );
      setReview(prepared);
      setCreating(false);
    } catch (error) {
      setError((error as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function prepareRow(intent: RowIntent) {
    setBusy(true);
    setError(null);
    try {
      const key = crypto.randomUUID();
      const reserved = await nativeDataApi.reserveRow(intent.dataset, key);
      remember(reserved, key);
      setReview(
        await nativeDataApi.prepareRow(
          intent.dataset.id,
          reserved.reviewId,
          mutationDocument(
            intent.dataset,
            reserved,
            key,
            intent.operation,
            intent.cells,
            intent.row,
          ),
        ),
      );
    } catch (error) {
      setError((error as Error).message);
      throw error;
    } finally {
      setBusy(false);
    }
  }
  async function apply() {
    if (!review || !applyKey || busy) return;
    setBusy(true);
    setUncertain(true);
    setError(null);
    try {
      setReview(await nativeDataApi.apply(review, applyKey));
      setUncertain(false);
      setReload((value) => value + 1);
    } catch (error) {
      setError((error as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function inspect() {
    if (!review || busy) return;
    setBusy(true);
    setError(null);
    try {
      const result = await (isOneOf(review.status, [
        NativeReviewStatus.APPLYING,
        NativeReviewStatus.UNKNOWN,
      ])
        ? nativeDataApi.reconcile(review.reviewId)
        : nativeDataApi.inspect(review.reviewId));
      setReview(result);
      setUncertain(false);
      if (result.status === NativeReviewStatus.SUCCEEDED) setReload((value) => value + 1);
    } catch (error) {
      setError((error as Error).message);
    } finally {
      setBusy(false);
    }
  }
  function close() {
    localReview.current = null;
    setReview(null);
    setCreating(false);
    setApplyKey(null);
    setParams((current) => {
      const next = new URLSearchParams(current);
      next.delete("reviewId");
      return next;
    });
    setReload((value) => value + 1);
  }
  const datasetReview =
    params.has("importReview") ||
    params.has("migrationReview") ||
    params.has("sharingReview") ||
    sharedReview;
  const blocked = busy || Boolean(reviewId) || datasetReview;
  const types = publishedCreationTypes(language);
  return (
    <section className="native-workbench form-stack">
      <header className="page-header">
        <h1>{t("app.dataTables2")}</h1>
        <p>{t("features.defineYourOwnTablesAndReviewEachChangeBeforeSaving")}</p>
      </header>
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      {!loaded && !error ? <p role="status">{t("features.loadingTables")}</p> : null}
      <div className="panel action-row">
        <label>
          {t("features.table")}{" "}
          <select
            value={selected}
            disabled={busy || creating || rowEditing || datasetReview}
            onChange={(event) => {
              setCreating(false);
              const next = new URLSearchParams(params);
              next.set("datasetId", event.target.value);
              setParams(next);
            }}
          >
            <option value="">{t("features.selectTable")}</option>
            {tables.map((table) => (
              <option key={table.id} value={table.id}>
                {table.label}
              </option>
            ))}
          </select>
        </label>
        <button
          type="button"
          className="primary-button"
          disabled={!types.includes(NativeFieldKind.TEXT) || blocked || rowEditing || creating}
          onClick={() => setCreating(true)}
        >
          {t("features.createTable")}
        </button>
      </div>
      {loaded && !tables.length ? (
        <p>{t("features.noTablesYetCreateATableToStartAddingRecords")}</p>
      ) : null}
      <button
        type="button"
        className="ghost-button"
        aria-expanded={showArchive}
        onClick={() => setShowArchive((value) => !value)}
      >
        {showArchive ? t("features.hideArchivedTables") : t("features.viewArchivedTables")}
      </button>
      {showArchive ? <NativeArchivePane revision={reload} /> : null}
      <button
        type="button"
        className="ghost-button"
        disabled={sharedReview}
        aria-expanded={showShared || sharedReview}
        onClick={() => setShowShared((value) => !value)}
      >
        {showShared ? t("features.hideSharedTables") : t("features.viewSharedTables")}
      </button>
      {showShared || sharedReview ? <NativeSharedPane /> : null}
      <button
        type="button"
        className="ghost-button"
        aria-expanded={circlePanel === "open"}
        onClick={() => setCirclePanel((value) => (value === "open" ? "hidden" : "open"))}
      >
        {circlePanel === "open" ? t("features.hideCircleZones") : t("features.manageCircleZones")}
      </button>
      {circlePanel === "closed" ? null : (
        <div hidden={circlePanel === "hidden"}>
          <NativeCircleEditor />
        </div>
      )}
      <button
        type="button"
        className="ghost-button"
        aria-expanded={showRules}
        onClick={() => {
          setActivationOpen(false);
          setParams(
            (current) => {
              const next = new URLSearchParams(current);
              if (showRules) next.delete("panel");
              else next.set("panel", "rules");
              return next;
            },
            { replace: true },
          );
        }}
      >
        {showRules ? t("features.hideConfigurableRules") : t("features.configureRules")}
      </button>
      {showRules ? (
        <ConfigurableRuleWorkbench
          language={language}
          activationOpen={activationOpen}
          onActivationChange={setActivationOpen}
        />
      ) : null}
      {review ? (
        <NativeReviewPanel
          review={review}
          busy={busy}
          uncertain={uncertain}
          onApply={() => void apply()}
          onInspect={() => void inspect()}
          onClose={close}
        />
      ) : null}
      {reviewId && !review && !busy ? (
        <div>
          <p role="status">{t("features.reviewNotLoadedInspectItsSavedOutcomeBeforeRetryingA")}</p>
          <button
            type="button"
            className="ghost-button"
            onClick={() => setInspectRetry((value) => value + 1)}
          >
            {t("features.loadSavedReview")}
          </button>
          <button type="button" className="ghost-button" onClick={close}>
            {t("features.backToTables")}
          </button>
        </div>
      ) : null}
      {creating && !reviewId ? (
        <CollectionForm
          busy={busy}
          types={types}
          tables={tables}
          resourceKinds={publishedReferenceKinds(language)}
          onPrepare={(draft) => void prepareCollection(draft)}
          onCancel={() => setCreating(false)}
        />
      ) : null}
      {selected ? (
        <NativeTablePane
          key={`${selected}:${reload}`}
          id={selected}
          blocked={blocked || creating}
          onPrepare={prepareRow}
          onEditingChange={setRowEditing}
          onArchive={() => {
            setShowArchive(true);
            setReload((value) => value + 1);
          }}
        />
      ) : null}
    </section>
  );
}
