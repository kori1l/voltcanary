import { Trans, useTranslation } from "react-i18next";
import { t } from "../../i18n";
import type { Dataset, ImportReview } from "./nativeDataApi";
import { NativeImportReceipts } from "./NativeImportReceipts";
import { NativeImportReviewMapping } from "./NativeImportReviewMapping";
import { ImportOutcomeCode, NativeImportStatus } from "./nativeImportStates";

const statusLabels: Record<NativeImportStatus, string> = {
  get PREPARED() {
    return t("features.readyForConfirmation");
  },
  get RUNNING() {
    return t("features.importInProgress");
  },
  get SUCCEEDED() {
    return t("features.importComplete");
  },
  get PARTIAL() {
    return t("features.importPartiallyComplete");
  },
  get FAILED() {
    return t("features.importFailed");
  },
  get CANCELLED() {
    return t("features.importCancelled");
  },
  get EXPIRED() {
    return t("features.importReviewExpired");
  },
  get REJECTED() {
    return t("features.validationFailed");
  },
};

/** What the server found in the file, and how much of it is stored. */
export function NativeImportReviewDetails({
  review,
  dataset,
  uncertain,
}: {
  review: ImportReview;
  dataset: Dataset;
  /** The last command got no answer, so the stored counts can be out of date. */
  uncertain: boolean;
}) {
  const { t } = useTranslation();
  return (
    <>
      <p role="status">
        {uncertain
          ? t("features.importOutcomeUnknownCheckTheSavedOutcomeBeforeContinuing")
          : statusLabels[review.status]}
      </p>
      <p>
        <Trans
          i18nKey="features.validInvalidExamined"
          values={{
            value0: review.validationComplete
              ? t("features.validationComplete")
              : t("features.validationIncompleteCountsCoverRecordsExaminedSoFar"),
            value1: review.validRows,
            value2: review.invalidRows,
            value3: review.processedRows,
          }}
        />
      </p>
      {review.totalRows === null ? (
        <p>{t("features.totalAndRemainingRecordCountsAreUnknown")}</p>
      ) : null}
      {review.validationComplete ? (
        <p>
          <Trans
            i18nKey="features.reviewedChangesInsertsUpdatesDeletions"
            values={{
              value0: review.typedDiff.inserts,
              value1: review.typedDiff.updates,
              value2: review.typedDiff.deletes,
            }}
          />
        </p>
      ) : null}
      {review.progress && review.totalRows !== null ? (
        <p>
          {review.progress.committedRows}{" "}
          {uncertain ? t("features.lastConfirmedCommitted") : t("features.committed2")}
          {!uncertain ? (
            <>
              {" "}
              · {review.totalRows - review.progress.committedRows}
              {review.status === NativeImportStatus.RUNNING
                ? t("features.pending2")
                : t("features.uncommitted")}
            </>
          ) : (
            t("features.currentRemainingCountUnknown")
          )}
        </p>
      ) : null}
      {review.progress && review.progress.committedRows > 0 ? (
        <NativeImportReceipts key={review.id} id={review.id} />
      ) : null}
      {review.reviewDigest ? (
        <details>
          <summary>{t("features.reviewDetails")}</summary>
          <p>
            <Trans
              i18nKey="features.reviewDigest3"
              values={{ value0: review.reviewDigest }}
              components={{ part0: <code /> }}
            />
          </p>
        </details>
      ) : null}
      <NativeImportReviewMapping diff={review.typedDiff} dataset={dataset} />
      {review.outcomeCode ? (
        <p>
          {review.outcomeCode === ImportOutcomeCode.ROW_LIMIT_REACHED
            ? t("features.validationStoppedAtTheConfiguredRecordLimit")
            : review.outcomeCode}
        </p>
      ) : null}
      {review.errors.length ? (
        <ul>
          {review.errors.map((entry, index) => (
            <li key={index}>
              {t("features.record")} {entry.recordOrdinal} · {entry.code}
            </li>
          ))}
        </ul>
      ) : null}
      {review.displayedErrorsTruncated ? (
        <p>{t("features.showingTheFirst100ValidationErrors")}</p>
      ) : null}
    </>
  );
}
