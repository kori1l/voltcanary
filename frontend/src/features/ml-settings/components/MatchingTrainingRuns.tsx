import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { MlTrainingRun } from "../../../analytics/mlTrainingApi";

export interface SubmittedTrainingRun {
  dataset: string;
  snapshot: string;
  family: string;
  algorithm: string;
  /** Runs that existed before the submission. */
  ids: Set<string>;
}

/** Runs that could be the result of a submission whose response was lost. */
export function MatchingTrainingRuns({
  runs,
  submitted,
  onSelect,
}: {
  runs: MlTrainingRun[];
  submitted: SubmittedTrainingRun | null;
  onSelect: (run: MlTrainingRun) => void;
}) {
  const { t } = useTranslation();
  return (
    <div>
      <p>{t("features.reviewExistingTrainingRunsBeforeQueueingAnotherMatchingLineageDoes")}</p>
      {runs
        .filter(
          (run) =>
            submitted &&
            !submitted.ids.has(run.id) &&
            run.datasetVersionId === submitted.dataset &&
            (run.featureSnapshotId ?? "") === submitted.snapshot &&
            run.modelFamily === submitted.family &&
            run.algorithm === submitted.algorithm,
        )
        .map((run) => (
          <button type="button" key={run.id} onClick={() => onSelect(run)}>
            <Trans
              i18nKey="features.useMatchingTrainingRun2"
              values={{ value0: run.id, value1: codeLabel(run.status) }}
            />
          </button>
        ))}
    </div>
  );
}
