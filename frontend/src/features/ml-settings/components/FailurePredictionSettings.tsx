import { codeLabel } from "../../../shared/codeLabel";
import type { Dispatch, SetStateAction } from "react";
import { Trans, useTranslation } from "react-i18next";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import { MAX_HORIZON_DAYS } from "../model/trainingTemplates";
import type { TrainingDraft } from "../hooks/useTrainingDraft";

/** Horizon and label requirements that only failure prediction training has. */
export function FailurePredictionSettings({
  draft,
  setDraft,
  snapshot,
  onEditingHorizon,
  onHorizonConfirmed,
}: {
  draft: TrainingDraft;
  setDraft: Dispatch<SetStateAction<TrainingDraft>>;
  snapshot?: MlFeatureSnapshotResponse;
  /** While the horizon is typed, the pipeline must not replace it. */
  onEditingHorizon: (editing: boolean) => void;
  onHorizonConfirmed: (horizonDays: number) => void;
}) {
  const { t } = useTranslation();
  const { modelFamily, failureHorizonDays, minimumPositiveLabels, minimumLabelCoverage } = draft;
  return (
    <section className="ml-inline-panel">
      <h3>{t("features.failurePredictionGates")}</h3>
      <div className="ml-form-grid">
        <label>
          {t("features.predictionHorizon")}{" "}
          <input
            min="1"
            max={MAX_HORIZON_DAYS}
            type="number"
            value={failureHorizonDays || ""}
            onFocus={() => {
              onEditingHorizon(true);
            }}
            onChange={(event) => {
              const value = Number(event.currentTarget.value);
              setDraft((current) => ({ ...current, failureHorizonDays: value }));
            }}
            onBlur={() => {
              onEditingHorizon(false);
              if (failureHorizonDays > 0 && failureHorizonDays <= MAX_HORIZON_DAYS)
                onHorizonConfirmed(failureHorizonDays);
            }}
          />
        </label>
        <label>
          {t("features.minimumPositiveLabels")}{" "}
          <input
            min="1"
            type="number"
            value={minimumPositiveLabels}
            onChange={(event) => {
              const value = Number(event.currentTarget.value);
              setDraft((current) => ({ ...current, minimumPositiveLabels: value }));
            }}
          />
        </label>
        <label>
          {t("features.minimumLabelCoverage")}{" "}
          <input
            max="1"
            min="0"
            step="0.01"
            type="number"
            value={minimumLabelCoverage}
            onChange={(event) => {
              const value = Number(event.currentTarget.value);
              setDraft((current) => ({ ...current, minimumLabelCoverage: value }));
            }}
          />
        </label>
      </div>
      {snapshot?.horizonDays && snapshot.horizonDays !== failureHorizonDays && (
        <div className="warning-message">
          {t("features.featureSnapshotHorizon")} {snapshot.horizonDays}{" "}
          {t("features.differsFromTrainingHorizon")} {failureHorizonDays}.
        </div>
      )}
      {snapshot?.modelFamily && snapshot.modelFamily !== modelFamily && (
        <div className="warning-message">
          {t("features.featureSnapshotFamily")} {codeLabel(snapshot.modelFamily)}{" "}
          {t("features.differsFromTrainingFamily")} {codeLabel(modelFamily)}.
        </div>
      )}
      <div className="ml-readout">
        <strong>{t("features.beforeQueueing")}</strong>
        <span>
          <Trans
            i18nKey="features.generateHorizonLabelsForDaysThenBuildAFailure"
            values={{ value0: failureHorizonDays }}
          />
        </span>
      </div>
    </section>
  );
}
