import { codeLabel } from "../../../shared/codeLabel";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import { lifecycleCommandLabel } from "../model/mlLifecycleActions";
import { ApprovalGateStatus } from "../../../analytics/approvalGateContract";
import { isOneOf } from "../../../shared/valueMembership";
import {
  MlModelStatus,
  MlModelFamily,
  type MlModelVersion,
} from "../../../analytics/mlModelContract";
import { approveMlModel, archiveMlModel, rejectMlModel } from "../../../analytics/mlModelsApi";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { Trans, useTranslation } from "react-i18next";
import {
  approvalGateSummary,
  formatGateValue,
  formatGateThreshold,
  type ApprovalGateSummary,
} from "../model/approvalGateSummary";
import { humanizeAlgorithm } from "../model/trainingTemplates";
import { useState } from "react";
import { useActionConfirmation } from "../../../components/useActionConfirmation";
import { useEntityCommands } from "../../../components/useEntityCommands";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { modelOriginLabel } from "../model/mlConsolePresentation";
import {
  formatDecimalMetric,
  formatPercentMetric,
  formatQualityValue,
  formatSignedMetric,
  humanizeFeatureName,
  humanizeKey,
  metricNumber,
} from "../model/metricPresentation";
import { StatusFilterSelect } from "./MlLifecycleFilter";

type MlModelAction = Exclude<
  MlLifecycleAction,
  typeof MlLifecycleAction.DELETE | typeof MlLifecycleAction.DISABLE
>;

export function MlModelsTab(props: {
  selectedModelId?: string;
  onClearSelection?: () => void;
  models: MlModelVersion[];
  modelsAvailable?: boolean;
  statusFilter: MlLifecycleStatusFilter;
  onChanged: () => Promise<void>;
  onConfirmed?: () => void;
  isDeletePending?: (id: string) => boolean;
  onDelete: (model: MlModelVersion) => Promise<void>;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const commands = useEntityCommands();
  const visibleModels = props.selectedModelId
    ? props.models.filter((model) => model.id === props.selectedModelId)
    : props.models;
  const [savedModels, setSavedModels] = useState<Record<string, MlModelVersion>>({});
  async function modelCommand(model: MlModelVersion, action: MlModelAction) {
    let reason = "";
    const label = lifecycleCommandLabel(action, `${model.modelKey} v${model.version}`);
    await commands.run(`model:${model.id}:${action}`, {
      label,
      review: async () => {
        const answer = await confirmation.confirm({
          title: lifecycleCommandLabel(action, t("features.model")),
          object: `${model.modelKey} v${model.version}`,
          impact:
            action === MlLifecycleAction.APPROVE
              ? t("features.makeThisVersionEligibleForDeploymentSelectionApprovalDoes")
              : action === MlLifecycleAction.REJECT
                ? t("features.rejectThisModelVersionForDeploymentExistingPolicyAnd")
                : t("features.archivesThisModelVersionWhileRetainingItsArtifactAnd"),
          reasonRequired: true,
        });
        reason = answer ?? "";
        return Boolean(answer);
      },
      mutate: () =>
        action === MlLifecycleAction.APPROVE
          ? approveMlModel(model.id, reason)
          : action === MlLifecycleAction.REJECT
            ? rejectMlModel(model.id, reason)
            : archiveMlModel(model.id, reason),
      onCommitted: (saved) => {
        props.onConfirmed?.();
        setSavedModels((current) => ({ ...current, [model.id]: saved }));
      },
      refresh: props.onChanged,
    });
  }
  return (
    <section className="panel">
      {confirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      <div className="section-header">
        <div>
          <h2>{t("features.modelRegistry")}</h2>
        </div>
        <StatusFilterSelect
          label={t("features.modelStatusFilter")}
          value={props.statusFilter}
          onChange={props.onFilterChange}
        />
      </div>
      {props.selectedModelId ? (
        <div className="action-row">
          <span>{t("features.selectedPredictionModel")}</span>
          <button type="button" className="ghost-button" onClick={props.onClearSelection}>
            {t("features.showAllModels")}
          </button>
        </div>
      ) : null}
      {props.modelsAvailable === false ? (
        <p>{t("features.modelRecordsUnavailableOrLoading")}</p>
      ) : visibleModels.length === 0 ? (
        <div className="empty-state">
          {props.selectedModelId
            ? t("features.selectedModelUnavailableOrOutsideTheCurrentStatusFilter")
            : t("features.noRegisteredModelVersionsYet")}
        </div>
      ) : (
        visibleModels.map((record) => {
          const model = savedModels[record.id] ?? record;
          const gates =
            model.family === MlModelFamily.FAILURE_PREDICTION ? approvalGateSummary(model) : null;
          const approveBlocked = Boolean(gates && !gates.promotionEligible);
          const modelLabel = `${model.modelKey} v${model.version}`;
          return (
            <div className="ml-model-row" key={model.id}>
              <div className="ml-model-body">
                <strong>{modelLabel}</strong>
                <span>
                  {codeLabel(model.family)} / {humanizeAlgorithm(model.algorithm)} /{" "}
                  {codeLabel(model.status)} / {modelOriginLabel(model)}
                </span>
                {model.family === MlModelFamily.FAILURE_PREDICTION ? (
                  <FailureModelCard gates={gates} model={model} />
                ) : (
                  <GenericModelMetrics model={model} />
                )}
              </div>
              <div className="action-row">
                {model.status !== MlModelStatus.APPROVED &&
                  model.status !== MlModelStatus.ACTIVE && (
                    <button
                      aria-label={t("features.approveValue", { value0: modelLabel })}
                      className="ghost-button"
                      disabled={
                        approveBlocked ||
                        commands.isPending(`model:${model.id}:${MlLifecycleAction.APPROVE}`)
                      }
                      onClick={() => void modelCommand(model, MlLifecycleAction.APPROVE)}
                      title={
                        approveBlocked
                          ? t("features.promotionGatesMustPassBeforeApproval")
                          : undefined
                      }
                      type="button"
                    >
                      {t("features.approve")}
                    </button>
                  )}
                {model.status !== MlModelStatus.REJECTED &&
                  model.status !== MlModelStatus.ACTIVE && (
                    <button
                      aria-label={t("features.rejectValue", { value0: modelLabel })}
                      className="ghost-button"
                      disabled={commands.isPending(`model:${model.id}:${MlLifecycleAction.REJECT}`)}
                      onClick={() => void modelCommand(model, MlLifecycleAction.REJECT)}
                      type="button"
                    >
                      {t("features.reject")}
                    </button>
                  )}
                {model.status !== MlModelStatus.ACTIVE && (
                  <button
                    aria-label={t("features.archiveValue", { value0: modelLabel })}
                    className="ghost-button"
                    disabled={commands.isPending(`model:${model.id}:${MlLifecycleAction.ARCHIVE}`)}
                    onClick={() => void modelCommand(model, MlLifecycleAction.ARCHIVE)}
                    type="button"
                  >
                    {t("features.archive")}
                  </button>
                )}
                {isOneOf(model.status, [MlModelStatus.CANDIDATE, MlModelStatus.REJECTED]) && (
                  <button
                    aria-label={t("features.deleteValue", { value0: modelLabel })}
                    className="ghost-button"
                    disabled={props.isDeletePending?.(model.id)}
                    onClick={() => void props.onDelete(model)}
                    type="button"
                  >
                    {t("devices.delete")}
                  </button>
                )}
              </div>
            </div>
          );
        })
      )}
    </section>
  );
}

function FailureModelCard({
  gates,
  model,
}: {
  gates: ApprovalGateSummary | null;
  model: MlModelVersion;
}) {
  const { t } = useTranslation();
  const metrics = model.evaluationMetrics ?? {};
  const horizonDays = metricNumber(metrics, "failureHorizonDays");
  const precision = metricNumber(metrics, "failurePrecision");
  const recall = metricNumber(metrics, "failureRecall");
  const prAuc = metricNumber(metrics, "failurePrAuc");
  const prAucLift = metricNumber(metrics, "failurePrAucLift");
  const falseAlerts = metricNumber(metrics, "failureFalseAlertsPerDeviceMonth");
  const leadTime = metricNumber(metrics, "failureAverageLeadTimeDays");
  const labelCoverage =
    metricNumber(metrics, "labelCoverage") ?? metricNumber(metrics, "failureLabelCoverage");
  const positives = metricNumber(metrics, "failurePositiveLabels");
  const negatives = metricNumber(metrics, "failureNegativeLabels");

  return (
    <div className="ml-model-card-summary">
      <div>
        <h3>
          {horizonDays
            ? t("features.valueDayFailureHorizon", { value0: horizonDays })
            : t("features.failureModelCard")}
        </h3>
        <p>{t("features.predictsConfirmedFailureOrCorrectiveMaintenanceRiskForOperatorReview")}</p>
      </div>
      <dl className="ml-model-metric-grid">
        <div>
          <dt>{t("features.precision")}</dt>
          <dd>{formatPercentMetric(precision)}</dd>
        </div>
        <div>
          <dt>{t("features.recall")}</dt>
          <dd>{formatPercentMetric(recall)}</dd>
        </div>
        <div>
          <dt>{t("features.prAuc")}</dt>
          <dd>{formatDecimalMetric(prAuc)}</dd>
        </div>
        <div>
          <dt>{t("features.prAucLift")}</dt>
          <dd>{formatSignedMetric(prAucLift)}</dd>
        </div>
        <div>
          <dt>{t("features.falseAlerts")}</dt>
          <dd>
            {falseAlerts === null
              ? t("features.nA")
              : t("features.valueDeviceMonth", { value0: formatDecimalMetric(falseAlerts) })}
          </dd>
        </div>
        <div>
          <dt>{t("features.leadTime")}</dt>
          <dd>
            {leadTime === null
              ? t("features.nA")
              : t("features.valueDays", { value0: formatDecimalMetric(leadTime) })}
          </dd>
        </div>
      </dl>
      <dl className="ml-model-lineage">
        <div>
          <dt>{t("features.labels")}</dt>
          <dd>
            {positives === null
              ? t("features.nA")
              : negatives === null
                ? t("features.valuePositive", { value0: positives })
                : t("features.valuePositiveValueNegative", {
                    value0: positives,
                    value1: negatives,
                  })}
          </dd>
        </div>
        <div>
          <dt>{t("features.coverage")}</dt>
          <dd>{formatPercentMetric(labelCoverage)}</dd>
        </div>
        <div>
          <dt>{t("features.dataset")}</dt>
          <dd className="mono-value">{model.datasetVersionId ?? t("aiAgent.unavailable")}</dd>
        </div>
        <div>
          <dt>{t("features.featureHash")}</dt>
          <dd className="mono-value">{model.featureSchemaHash ?? t("aiAgent.unavailable")}</dd>
        </div>
        <div>
          <dt>{t("features.artifact")}</dt>
          <dd className="mono-value">
            {model.artifactHash ??
              model.artifactManifestUri ??
              model.artifactUri ??
              t("aiAgent.unavailable")}
          </dd>
        </div>
      </dl>
      {gates && <ApprovalGatePanel gates={gates} />}
    </div>
  );
}

function ApprovalGatePanel({ gates }: { gates: ApprovalGateSummary }) {
  const { t } = useTranslation();
  return (
    <section
      className={
        gates.promotionEligible
          ? "ml-gate-panel ml-gate-panel-pass"
          : "ml-gate-panel ml-gate-panel-blocked"
      }
      aria-label={t("features.promotionGates")}
    >
      <div>
        <strong>
          {gates.status === ApprovalGateStatus.UNAVAILABLE
            ? t("features.promotionReadinessUnavailable")
            : gates.promotionEligible
              ? t("features.promotionGatesPassed")
              : t("features.promotionBlocked")}
        </strong>
        <span>
          {gates.profileId
            ? `${gates.profileId}${gates.profileVersion ? ` / ${gates.profileVersion}` : ""}`
            : gates.promotionEligible
              ? t("features.thisCandidateIsEligibleForApproval")
              : t("features.serverApprovalGatesAreRequiredBeforeApproval")}
          {gates.thresholdSource ? ` / ${gates.thresholdSource}` : ""}
        </span>
      </div>
      {gates.criteria.length > 0 && (
        <dl className="ml-gate-list">
          {gates.criteria.map((gate) => (
            <div key={gate.name}>
              <dt>
                {humanizeFeatureName(gate.name)} /{" "}
                {gate.passed ? t("features.pass") : t("features.fail")}
              </dt>
              <dd>
                <Trans
                  i18nKey="features.observedRequired"
                  values={{
                    value0: gate.reason,
                    value1: formatGateValue(gate),
                    value2: formatGateThreshold(gate),
                  }}
                />
              </dd>
            </div>
          ))}
        </dl>
      )}
    </section>
  );
}

function GenericModelMetrics({ model }: { model: MlModelVersion }) {
  const { t } = useTranslation();
  const entries = Object.entries(model.evaluationMetrics ?? {});
  if (entries.length === 0) {
    return <small>{t("features.noEvaluationMetricsCapturedYet")}</small>;
  }
  return (
    <dl className="ml-model-lineage">
      {entries.slice(0, 6).map(([key, value]) => (
        <div key={key}>
          <dt>{humanizeKey(key)}</dt>
          <dd>{formatQualityValue(value)}</dd>
        </div>
      ))}
    </dl>
  );
}
