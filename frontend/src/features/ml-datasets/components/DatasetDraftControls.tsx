import { codeLabel } from "../../../shared/codeLabel";
import { CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import { Trans, useTranslation } from "react-i18next";
import { MlTrainingSplitStrategy } from "../../../analytics/mlDatasetContract";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { MAX_HORIZON_DAYS } from "../../ml-settings/model/trainingTemplates";
import type {
  DatasetWorkbenchDraft,
  DatasetWorkbenchQuickRange,
} from "../model/datasetWorkbench.types";
import { applyQuickRange, DEFAULT_HORIZON_DAYS } from "../model/datasetWorkbench.utils";
import { humanizeModelFamily } from "../model/datasetWorkbenchFormat";

interface DraftControls {
  draft: DatasetWorkbenchDraft;
  onPatch: (patch: Partial<DatasetWorkbenchDraft>, affectsPreview?: boolean) => void;
}

/** Name, model family and period of a new dataset. */
export function DatasetScopeControls({
  draft,
  onPatch,
  onModelFamilyChange,
}: DraftControls & {
  onModelFamilyChange: (modelFamily: DatasetWorkbenchDraft["modelFamily"]) => void;
}) {
  const { t } = useTranslation();
  function selectQuickRange(quickRange: DatasetWorkbenchQuickRange) {
    if (quickRange === CUSTOM_TIME_RANGE) {
      onPatch({ quickRange });
      return;
    }
    onPatch(applyQuickRange(quickRange));
  }
  return (
    <section
      className="workbench-section workbench-header-controls"
      aria-label={t("features.workbenchControls")}
    >
      <div className="workbench-control-grid workbench-control-grid-wide">
        <label>
          {t("features.datasetName")}{" "}
          <input
            value={draft.name}
            onChange={(event) => onPatch({ name: event.target.value }, false)}
            required
          />
        </label>
        <label>
          {t("features.description")}{" "}
          <input
            value={draft.description}
            onChange={(event) => onPatch({ description: event.target.value }, false)}
          />
        </label>
        <label>
          {t("design.modelFamily")}{" "}
          <select
            value={draft.modelFamily}
            onChange={(event) => {
              const modelFamily = event.target.value as DatasetWorkbenchDraft["modelFamily"];
              onPatch({
                modelFamily,
                horizonDays:
                  modelFamily === MlModelFamily.FAILURE_PREDICTION
                    ? draft.horizonDays
                    : DEFAULT_HORIZON_DAYS,
              });
              onModelFamilyChange(modelFamily);
            }}
          >
            <option value={MlModelFamily.ANOMALY_DETECTION}>
              {t("features.anomalyDetection")}
            </option>
            <option value={MlModelFamily.FAILURE_PREDICTION}>
              {t("design.failurePrediction")}
            </option>
          </select>
        </label>
        {draft.modelFamily === MlModelFamily.FAILURE_PREDICTION && (
          <label>
            {t("features.failureHorizon")}{" "}
            <input
              min="1"
              max={MAX_HORIZON_DAYS}
              type="number"
              value={draft.horizonDays}
              onChange={(event) => onPatch({ horizonDays: Number(event.target.value) })}
            />
          </label>
        )}
        <label>
          {t("features.quickRange")}{" "}
          <select
            value={draft.quickRange}
            onChange={(event) => selectQuickRange(event.target.value as DatasetWorkbenchQuickRange)}
          >
            <option value="24h">{t("features.last24Hours")}</option>
            <option value="7d">{t("features.last7Days")}</option>
            <option value="30d">{t("features.last30Days")}</option>
            <option value={CUSTOM_TIME_RANGE}>{t("devices.custom")}</option>
          </select>
        </label>
      </div>
      <div className="workbench-current-intent">
        <strong>{humanizeModelFamily(draft.modelFamily)}</strong>
        <span>
          <Trans
            i18nKey="features.devicesMetrics"
            values={{
              value0: draft.deviceIds.length,
              value1: draft.selectedMetrics.length,
              value2: codeLabel(draft.splitStrategy),
            }}
          />
        </span>
      </div>
    </section>
  );
}

/** Split and sampling limits of a new dataset. */
export function DatasetQualityControls({ draft, onPatch }: DraftControls) {
  const { t } = useTranslation();
  return (
    <div className="workbench-control-grid">
      <label>
        {t("features.split")}{" "}
        <select
          value={draft.splitStrategy}
          onChange={(event) =>
            onPatch({
              splitStrategy: event.target.value as DatasetWorkbenchDraft["splitStrategy"],
            })
          }
        >
          <option value={MlTrainingSplitStrategy.TIME_BASED}>{t("features.timeBased")}</option>
          <option value={MlTrainingSplitStrategy.DEVICE_BASED}>{t("features.deviceBased")}</option>
          <option value={MlTrainingSplitStrategy.RANDOM}>{t("features.random")}</option>
        </select>
      </label>
      <label>
        {t("features.featureConfig")}{" "}
        <input
          value={draft.featureConfigVersion}
          onChange={(event) => onPatch({ featureConfigVersion: event.target.value })}
        />
      </label>
      <label>
        {t("features.minSamples")}{" "}
        <input
          min="1"
          type="number"
          value={draft.minSamplesPerMetric}
          onChange={(event) => onPatch({ minSamplesPerMetric: Number(event.target.value) })}
        />
      </label>
      <label>
        {t("features.maxGapSeconds")}{" "}
        <input
          min="1"
          type="number"
          value={draft.maxSamplingGapSeconds}
          onChange={(event) => onPatch({ maxSamplingGapSeconds: Number(event.target.value) })}
        />
      </label>
    </div>
  );
}
