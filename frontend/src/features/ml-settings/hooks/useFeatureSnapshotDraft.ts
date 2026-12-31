import {
  DEFAULT_FEATURE_TEMPLATE_ID,
  DEFAULT_FEATURE_TEMPLATE_VERSION,
  defaultFeatureFamilies,
} from "../model/trainingTemplates";
import { useEffect, useState } from "react";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { DatasetWorkbenchDefaults } from "../../ml-datasets/model/datasetWorkbench.types";
import {
  splitList,
  type FeatureSnapshotConfig,
  type WorkflowMode,
} from "../model/mlConsolePresentation";

const DEFAULT_HORIZON_DAYS = 30;
const DEFAULT_ROLLING_WINDOW_SAMPLES = 6;
const DEFAULT_MISSING_GAP_SECONDS = 21_600;
const FEATURE_SET_VERSION = "feature-set-v1";
const FEATURE_CODE_VERSION = "analytics-feature-pipeline-v1";

const familyText = (family: WorkflowMode) => defaultFeatureFamilies(family).join("\n");

/** Settings of the next feature snapshot. The model family follows the selected workflow. */
export function useFeatureSnapshotDraft(
  workflowMode: WorkflowMode,
  onWorkflowModeChange: (mode: WorkflowMode) => void,
) {
  const [values, setValues] = useState({
    modelFamily: workflowMode,
    horizonDays: DEFAULT_HORIZON_DAYS,
    featureTemplateId: DEFAULT_FEATURE_TEMPLATE_ID,
    featureTemplateVersion: DEFAULT_FEATURE_TEMPLATE_VERSION,
    rollingWindowSize: DEFAULT_ROLLING_WINDOW_SAMPLES,
    missingGapSeconds: DEFAULT_MISSING_GAP_SECONDS,
    featureFamiliesText: familyText(workflowMode),
  });
  const update = (change: Partial<typeof values>) =>
    setValues((current) => ({ ...current, ...change }));
  useEffect(() => {
    setValues((current) => ({
      ...current,
      modelFamily: workflowMode,
      featureFamiliesText: familyText(workflowMode),
    }));
  }, [workflowMode]);

  function chooseModelFamily(modelFamily: WorkflowMode) {
    update({ modelFamily, featureFamiliesText: familyText(modelFamily) });
    onWorkflowModeChange(modelFamily);
  }
  function applyDefaults(defaults: DatasetWorkbenchDefaults) {
    chooseModelFamily(defaults.modelFamily);
    update({ horizonDays: defaults.horizonDays ?? DEFAULT_HORIZON_DAYS });
  }
  const needsHorizon = values.modelFamily === MlModelFamily.FAILURE_PREDICTION;
  function request(datasetVersionId: string): FeatureSnapshotConfig {
    const { featureFamiliesText, horizonDays, ...settings } = values;
    return {
      ...settings,
      datasetVersionId,
      featureSetVersion: FEATURE_SET_VERSION,
      codeConfigVersion: FEATURE_CODE_VERSION,
      enabledFeatureFamilies: splitList(featureFamiliesText),
      horizonDays: needsHorizon ? horizonDays : null,
    };
  }
  return {
    values,
    update,
    chooseModelFamily,
    applyDefaults,
    request,
    valid: !needsHorizon || values.horizonDays >= 1,
  };
}
