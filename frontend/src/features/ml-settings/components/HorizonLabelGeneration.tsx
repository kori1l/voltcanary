import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { MlHorizonLabelGenerationStatus } from "../../../analytics/mlLabelsApi";
import i18n from "../../../i18n";
import type { useHorizonLabelGeneration } from "../hooks/useHorizonLabelGeneration";
import { MAX_HORIZON_DAYS } from "../model/trainingTemplates";

/** Generates failure labels for a prediction horizon and shows the state of that job. */
export function HorizonLabelGeneration({
  generation,
  datasets,
  horizonDays,
  onHorizonChange,
  includePreventiveMaintenance,
  onIncludePreventiveMaintenanceChange,
}: {
  generation: ReturnType<typeof useHorizonLabelGeneration>;
  datasets: MlDatasetSummary[];
  horizonDays: number;
  onHorizonChange: (days: number) => void;
  includePreventiveMaintenance: boolean;
  onIncludePreventiveMaintenanceChange: (include: boolean) => void;
}) {
  const { t } = useTranslation();
  const {
    generationJob,
    generationStatusMessage,
    generationResult,
    generationActive,
    generateLabels,
    refreshGenerationStatus,
  } = generation;
  return (
    <section className="ml-inline-panel">
      <h3>{t("features.horizonLabels")}</h3>
      <div className="ml-form-grid">
        <label>
          {t("features.horizonDays")}{" "}
          <input
            min="1"
            max={MAX_HORIZON_DAYS}
            type="number"
            value={horizonDays}
            onChange={(event) => onHorizonChange(Number(event.target.value))}
          />
        </label>
        <label className="checkbox-label">
          <input
            checked={includePreventiveMaintenance}
            onChange={(event) => onIncludePreventiveMaintenanceChange(event.target.checked)}
            type="checkbox"
          />{" "}
          {t("features.includePreventiveMaintenance")}
        </label>
      </div>
      <div className="action-row action-row-start">
        <button
          className="ghost-button"
          disabled={generationActive}
          onClick={() => void generateLabels()}
          type="button"
        >
          {generationActive
            ? t("features.generationActive")
            : generationJob?.status === MlHorizonLabelGenerationStatus.FAILED
              ? t("features.retryHorizonLabels")
              : t("features.generateHorizonLabels")}
        </button>
        {generationJob && (
          <button
            className="ghost-button"
            onClick={() => void refreshGenerationStatus()}
            type="button"
          >
            {t("features.checkGenerationStatus")}
          </button>
        )}
      </div>
      {generationStatusMessage && (
        <div
          className={
            generationJob?.status === MlHorizonLabelGenerationStatus.COMPLETED
              ? "success-message"
              : "warning-message"
          }
        >
          {generationStatusMessage}
        </div>
      )}
      {generationJob && (
        <dl className="ml-quality-grid">
          <div>
            <dt>{t("devices.status")}</dt>
            <dd>{codeLabel(generationJob.status)}</dd>
          </div>
          <div>
            <dt>{t("devices.job")}</dt>
            <dd className="mono-value">{generationJob.jobId}</dd>
          </div>
          <div>
            <dt>{t("features.submitted")}</dt>
            <dd>{new Date(generationJob.submittedAt).toLocaleString(i18n.resolvedLanguage)}</dd>
          </div>
          <div>
            <dt>{t("features.progress")}</dt>
            <dd>
              {generationJob.progress === null
                ? t("aiAgent.unavailable")
                : `${generationJob.progress}%`}
            </dd>
          </div>
          <div>
            <dt>{t("features.generationScope")}</dt>
            <dd>
              <Trans
                i18nKey="features.dayHorizon2"
                values={{
                  value0:
                    datasets.find(
                      (dataset) => dataset.datasetVersionId === generationJob.datasetVersionId,
                    )?.name ?? t("features.datasetContextUnavailable"),
                  value1: generationJob.horizonDays,
                }}
              />
            </dd>
          </div>
        </dl>
      )}
      {generationResult && (
        <dl className="ml-quality-grid">
          <div>
            <dt>{t("features.generated")}</dt>
            <dd>{generationResult.generatedLabels}</dd>
          </div>
          <div>
            <dt>{t("features.positive2")}</dt>
            <dd>{generationResult.positiveLabels}</dd>
          </div>
          <div>
            <dt>{t("features.normal3")}</dt>
            <dd>{generationResult.normalLabels}</dd>
          </div>
          <div>
            <dt>{t("features.unobservable2")}</dt>
            <dd>{generationResult.unobservableRows}</dd>
          </div>
          <div>
            <dt>{t("features.lineage")}</dt>
            <dd className="mono-value">{generationResult.lineageHash}</dd>
          </div>
        </dl>
      )}
    </section>
  );
}
