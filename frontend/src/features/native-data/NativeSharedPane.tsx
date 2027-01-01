import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { listWorkspaces, type Workspace } from "../workspaces/workspacesApi";
import { nativeDataApi, type SharedTable } from "./nativeDataApi";
import { SavedSharedReview } from "./SavedSharedReview";
import { SharedRecords } from "./SharedRecords";

export const reviewParams = [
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
