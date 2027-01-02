import { codeLabel } from "../../../shared/codeLabel";
import { DatasetPipelineStepStatus } from "../../ml-datasets/model/datasetWorkbench.types";
import { isOneOf } from "../../../shared/valueMembership";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { Trans, useTranslation } from "react-i18next";
import { DatasetPipelineStep } from "../../../features/ml-datasets/model/datasetWorkbench.types";

import { WorkflowMode } from "../model/mlConsolePresentation";
export function WorkflowPipelineRail(props: {
  mode: WorkflowMode;
  onModeChange: (mode: WorkflowMode) => void;
  steps: DatasetPipelineStep[];
  onStep: (id: string) => void;
}) {
  const { t } = useTranslation();
  return (
    <section className="ml-pipeline-rail" aria-label={t("features.mlLifecyclePipeline")}>
      <div className="ml-pipeline-mode" role="group" aria-label={t("features.workflowMode")}>
        <button
          className={
            props.mode === MlModelFamily.ANOMALY_DETECTION ? "ml-pipeline-mode-active" : ""
          }
          onClick={() => props.onModeChange(MlModelFamily.ANOMALY_DETECTION)}
          type="button"
        >
          {t("features.anomalyDetection")}
        </button>
        <button
          className={
            props.mode === MlModelFamily.FAILURE_PREDICTION ? "ml-pipeline-mode-active" : ""
          }
          onClick={() => props.onModeChange(MlModelFamily.FAILURE_PREDICTION)}
          type="button"
        >
          {t("design.failurePrediction")}
        </button>
      </div>
      <details>
        <summary>
          <Trans
            i18nKey="features.pipelinePrerequisitesReady"
            values={{
              value0: props.steps.filter((step) => step.status === DatasetPipelineStepStatus.READY)
                .length,
              value1: props.steps.length,
            }}
          />
        </summary>
        <ol className="ml-pipeline-steps">
          {props.steps.map((step) => (
            <li className={`ml-pipeline-step ml-pipeline-step-${step.status}`} key={step.id}>
              <strong>{step.label}</strong>
              <span>{codeLabel(step.status)}</span>
              <small>{step.detail}</small>
              <button type="button" className="ghost-button" onClick={() => props.onStep(step.id)}>
                {isOneOf(step.status, [
                  DatasetPipelineStepStatus.QUEUED,
                  DatasetPipelineStepStatus.RUNNING,
                ])
                  ? t("features.reviewProgress")
                  : isOneOf(step.status, [
                        DatasetPipelineStepStatus.UNAVAILABLE,
                        DatasetPipelineStepStatus.LOADING,
                        DatasetPipelineStepStatus.STALE,
                      ])
                    ? t("features.verify")
                    : step.status === DatasetPipelineStepStatus.READY
                      ? t("features.review")
                      : t("features.resolvePrerequisite")}{" "}
                {step.label}
              </button>
            </li>
          ))}
        </ol>
      </details>
    </section>
  );
}
