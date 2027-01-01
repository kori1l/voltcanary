import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { LoadFailure } from "../../components/LoadFailure";
import { RowMutationOperation, rowMutationTitles } from "./nativeRowMutationContract";
import { NativeReviewStatus, nativeReviewStatusLabels } from "./nativeReviewContract";
import { isOneOf } from "../../shared/valueMembership";
import i18n from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { nativeDataApi, type Dataset, type Review } from "./nativeDataApi";
import { displayLiteral } from "./nativeDocuments";
import { NativeCollectionPreview, readNativeCollectionDefinition } from "./NativeCollectionPreview";

const REVIEW_CLOCK_REFRESH_MS = 1000;

export function NativeReviewPanel({
  review,
  busy,
  uncertain,
  onApply,
  onInspect,
  onClose,
  scopedDataset,
}: {
  review: Review;
  busy: boolean;
  uncertain: boolean;
  onApply: () => void;
  onInspect: () => void;
  onClose: () => void;
  scopedDataset?: Dataset;
}) {
  const { t } = useTranslation();
  const [loadedDataset, setDataset] = useState<Dataset | null>(null);
  const dataset = scopedDataset ?? loadedDataset;
  const [datasetFailed, setDatasetFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [clock, setClock] = useState(Date.now());
  const operation = review.typedDiff?.operation;
  useTriggeredEffect([attempt], [review.resourceId, operation, scopedDataset], () => {
    setDataset(null);
    setDatasetFailed(false);
    if (!operation || scopedDataset) return;
    const controller = new AbortController();
    void nativeDataApi
      .describe(review.resourceId, controller.signal)
      .then(setDataset)
      .catch(() => {
        if (!controller.signal.aborted) setDatasetFailed(true);
      });
    return () => controller.abort();
  });
  useEffect(() => {
    const timer = window.setInterval(() => setClock(Date.now()), REVIEW_CLOCK_REFRESH_MS);
    return () => clearInterval(timer);
  }, []);
  const dispatched =
    uncertain || isOneOf(review.status, [NativeReviewStatus.APPLYING, NativeReviewStatus.UNKNOWN]);
  const expired = clock >= Date.parse(review.expiresAt);
  const collection = operation ? null : readNativeCollectionDefinition(review.typedDiff);
  const pairs = [...(review.typedDiff?.key ?? []), ...(review.typedDiff?.values ?? [])];
  return (
    <section className="panel native-review" aria-label={t("features.preparedReview")}>
      <h2>
        <Trans
          i18nKey="features.review3"
          values={{
            value0: operation ? t(rowMutationTitles[operation]) : t("features.createTable"),
            value1: review.revision,
          }}
        />
      </h2>
      <p role="status">
        {dispatched
          ? t("features.outcomeUnconfirmedInspectTheExistingOperationBeforeContinuing")
          : review.status === NativeReviewStatus.SUCCEEDED
            ? t("features.savedSuccessfully")
            : review.status === NativeReviewStatus.FAILED
              ? t("features.theOperationFailed")
              : t(nativeReviewStatusLabels[review.status])}
      </p>
      {review.outcomeCode ? <p role="alert">{review.outcomeCode}</p> : null}
      {collection ? (
        <NativeCollectionPreview definition={collection} />
      ) : !operation && review.typedDiff ? (
        <p role="alert">{t("features.tablePreviewUnavailableInspectTheSavedReview")}</p>
      ) : null}
      {operation ? (
        <>
          {datasetFailed && !dataset ? (
            <LoadFailure
              message={t("features.reviewedTableDidNotLoad")}
              onRetry={() => setAttempt((value) => value + 1)}
            />
          ) : (
            <h3>{dataset?.definition.label ?? t("features.loadingTable")}</h3>
          )}
          <dl>
            {pairs.map((pair) => (
              <div key={pair.fieldId}>
                <dt>
                  {dataset?.definition.fields.find((field) => field.id === pair.fieldId)?.label ??
                    t("features.rowIdentity")}
                </dt>
                <dd>{displayLiteral(pair.literal)}</dd>
              </div>
            ))}
          </dl>
          {operation === RowMutationOperation.DELETE ? (
            <p>{t("features.thisRemovesTheSelectedRow")}</p>
          ) : null}
        </>
      ) : null}
      {operation === RowMutationOperation.UPDATE ? (
        <p>{t("features.onlyTheListedFieldsChangeOtherValuesRemainUnchanged")}</p>
      ) : null}
      <p>
        <Trans
          i18nKey="features.expires3"
          values={{
            value0: new Date(review.expiresAt).toLocaleString(i18n.resolvedLanguage),
            value1: expired ? t("features.expired") : "",
          }}
        />
      </p>
      <div className="action-row">
        {review.status === NativeReviewStatus.PREPARED && !dispatched ? (
          <button
            type="button"
            className="primary-button"
            disabled={
              busy ||
              expired ||
              Boolean(operation && !dataset) ||
              Boolean(!operation && !collection)
            }
            onClick={onApply}
          >
            {t("features.confirmAndSave")}
          </button>
        ) : null}
        <button type="button" className="ghost-button" disabled={busy} onClick={onInspect}>
          {t("features.inspectSavedOutcome")}
        </button>
        {!dispatched ? (
          <button type="button" className="ghost-button" disabled={busy} onClick={onClose}>
            {review.status === NativeReviewStatus.SUCCEEDED
              ? t("devices.done")
              : t("features.closeReview")}
          </button>
        ) : null}
      </div>
      <details>
        <summary>{t("features.reviewDetails")}</summary>
        <dl>
          <dt>{t("features.review")}</dt>
          <dd>{review.reviewId}</dd>
          <dt>{t("features.receipt")}</dt>
          <dd>{review.receiptId}</dd>
          <dt>{t("features.digest2")}</dt>
          <dd>{review.reviewDigest ?? t("features.notPrepared")}</dd>
        </dl>
      </details>
    </section>
  );
}
