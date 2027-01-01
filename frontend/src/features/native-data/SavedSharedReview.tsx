import { nativeReviewStatusLabels } from "./nativeReviewContract";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { nativeDataApi, type Dataset, type Review } from "./nativeDataApi";
import { NativeReviewPanel } from "./NativeReviewPanel";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { INITIAL_RELOAD_REVISION, RELOAD_REVISION_STEP } from "./SharedRecords";

export function SavedSharedReview({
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
  useTriggeredEffect([reload], [workspace, account, dataset, grant, reviewId], () => {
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
  });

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
