import { codeLabel } from "../../../shared/codeLabel";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import { Trans, useTranslation } from "react-i18next";
import type { PipelineContext, PipelineEvidence } from "../model/pipelineContext";

export function PipelineContextSelection({
  context,
  evidence,
  onChange,
}: {
  context: PipelineContext;
  evidence: PipelineEvidence;
  onChange: (value: Partial<PipelineContext>) => void;
}) {
  const { t } = useTranslation();
  return (
    <section className="panel">
      <h2>{t("features.selectedPipeline")}</h2>
      <p>{t("features.readinessAppliesToThisLineageAndLoadedAccountDeviceScope")}</p>
      <div className="ml-control-grid">
        <label>
          {t("features.pipelineDataset")}{" "}
          <select
            value={context.datasetVersionId}
            onChange={(event) =>
              onChange({
                datasetVersionId: event.target.value,
                snapshotId: "",
                runId: "",
                modelId: "",
                policyId: "",
              })
            }
          >
            <option value="">{t("features.selectDatasetVersion")}</option>
            {evidence.datasets.map((item) => (
              <option key={item.datasetVersionId} value={item.datasetVersionId}>
                <Trans
                  i18nKey="features.v9"
                  values={{
                    value0: item.name,
                    value1: item.version,
                    value2: codeLabel(item.status),
                  }}
                />
              </option>
            ))}
          </select>
        </label>
        {context.family === MlModelFamily.FAILURE_PREDICTION ? (
          <label>
            {t("features.pipelineHorizonDays")}
            <input
              type="number"
              min={1}
              value={context.horizonDays ?? ""}
              onChange={(event) =>
                onChange({ horizonDays: event.target.value ? Number(event.target.value) : null })
              }
            />
          </label>
        ) : null}
        <label>
          {t("features.pipelineSnapshot")}{" "}
          <select
            value={context.snapshotId}
            onChange={(event) =>
              onChange({ snapshotId: event.target.value, runId: "", modelId: "", policyId: "" })
            }
          >
            <option value="">{t("features.selectFeatureSnapshot")}</option>
            {evidence.snapshots.map((item) => (
              <option key={item.id} value={item.id}>
                <Trans
                  i18nKey="features.days2"
                  values={{
                    value0: item.id,
                    value1: item.modelFamily
                      ? codeLabel(item.modelFamily)
                      : t("features.unknownFamily"),
                    value2: item.horizonDays ?? t("features.no"),
                  }}
                />
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.pipelineTrainingRun")}{" "}
          <select
            value={context.runId}
            onChange={(event) => onChange({ runId: event.target.value, modelId: "", policyId: "" })}
          >
            <option value="">{t("features.selectTrainingRun")}</option>
            {evidence.runs.map((item) => (
              <option key={item.id} value={item.id}>
                {item.id} · {codeLabel(item.modelFamily)} · {codeLabel(item.status)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.pipelineModel")}{" "}
          <select
            value={context.modelId}
            onChange={(event) => onChange({ modelId: event.target.value, policyId: "" })}
          >
            <option value="">{t("features.selectModel")}</option>
            {evidence.models.map((item) => (
              <option key={item.id} value={item.id}>
                <Trans
                  i18nKey="features.v9"
                  values={{
                    value0: item.modelKey,
                    value1: item.version,
                    value2: codeLabel(item.status),
                  }}
                />
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.pipelinePolicy")}{" "}
          <select
            value={context.policyId}
            onChange={(event) => onChange({ policyId: event.target.value })}
          >
            <option value="">{t("features.selectDeploymentPolicy")}</option>
            {evidence.policies.map((item) => (
              <option key={item.id} value={item.id}>
                {codeLabel(item.scope)} · {codeLabel(item.mode)} · {item.id}
              </option>
            ))}
          </select>
        </label>
      </div>
      <p>
        <Trans
          i18nKey="features.scope3"
          values={{
            value0: context.deviceId
              ? t("features.deviceValue", { value0: context.deviceId })
              : t("features.loadedAccount"),
            value1: context.accountId
              ? t("features.accountLoaded")
              : t("features.loadAccountDeviceSettingsToVerifyOwnership"),
          }}
        />
      </p>
    </section>
  );
}
