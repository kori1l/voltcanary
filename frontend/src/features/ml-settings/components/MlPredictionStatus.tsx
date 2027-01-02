import { codeLabel } from "../../../shared/codeLabel";
import { BASELINE_POLICY_SOURCE, MlDeploymentMode } from "../../../analytics/mlDeploymentContract";
import {
  failureRiskBandLabel,
  predictionModelTypeLabel,
  predictionFallbackLabel,
  predictionPathLabel,
} from "../model/predictionPresentation";
import { Trans, useTranslation } from "react-i18next";
import { PredictionResponse } from "../../../analytics/analyticsApi";

import {
  statusText,
  formatCanaryState,
  RiskDriverView,
  normalizeRiskDrivers,
  readableDriverDirection,
  formatTrainingWindow,
} from "../model/mlConsolePresentation";
import {
  formatPercentMetric,
  formatSignedMetric,
  humanizeFeatureName,
  formatDriverNumber,
} from "../model/metricPresentation";
const PERCENT_SCALE = 100;
const MIN_DRIVER_BAR_WIDTH_PERCENT = 6;
const MIN_DRIVER_CONTRIBUTION_SCALE = 0.000001;
const SIGNALS_JSON_INDENT = 2;

export function MlStatus({
  prediction,
  error,
  deviceMode,
}: {
  prediction: PredictionResponse | null;
  error: string | null;
  deviceMode: boolean;
}) {
  const { t } = useTranslation();
  if (!deviceMode)
    return (
      <section className="panel">
        <h2>{t("features.latestPrediction")}</h2>
        <div className="empty-state">{t("features.selectADeviceToInspectReadOnlyMlMetadata")}</div>
      </section>
    );
  if (!prediction)
    return (
      <section className="panel">
        <h2>{t("features.latestPrediction")}</h2>
        <div className="empty-state">
          {error ?? t("features.predictionMetadataIsUnavailableSettingsRemainEditable")}
        </div>
      </section>
    );
  const explanations = prediction.explanations ?? [];
  const riskDrivers = normalizeRiskDrivers(prediction.riskDrivers ?? []);
  const hasFailureRisk =
    prediction.failureRiskScore !== null && prediction.failureRiskScore !== undefined;
  return (
    <section className="panel">
      <div className="section-header">
        <div>
          <h2>{t("features.latestPrediction")}</h2>
          <p>{t("features.readOnlyTraceability")}</p>
        </div>
        <span className="status-badge">{statusText(prediction.predictionStatus)}</span>
      </div>
      {hasFailureRisk && <FailureRiskDetail prediction={prediction} riskDrivers={riskDrivers} />}
      <dl className="detail-list">
        <div>
          <dt>{t("devices.model")}</dt>
          <dd>
            {prediction.modelName} / {prediction.modelVersion}
          </dd>
        </div>
        <div>
          <dt>{t("features.familyType")}</dt>
          <dd>
            {prediction.modelFamily ? codeLabel(prediction.modelFamily) : t("aiAgent.unknown")} /{" "}
            {predictionModelTypeLabel(prediction.modelType)}
          </dd>
        </div>
        <div>
          <dt>{t("features.modelStatus")}</dt>
          <dd>
            {prediction.modelStatus ? codeLabel(prediction.modelStatus) : t("aiAgent.unknown")}
          </dd>
        </div>
        <div>
          <dt>{t("features.policy")}</dt>
          <dd>
            {codeLabel(prediction.policySource ?? BASELINE_POLICY_SOURCE)} /{" "}
            {codeLabel(prediction.deploymentMode ?? MlDeploymentMode.DISABLED)}
          </dd>
        </div>
        <div>
          <dt>{t("features.predictionPath")}</dt>
          <dd>{predictionPathLabel(prediction.predictionPath)}</dd>
        </div>
        <div>
          <dt>{t("devices.deviceType")}</dt>
          <dd>
            {prediction.resolvedDeviceType
              ? codeLabel(prediction.resolvedDeviceType)
              : t("aiAgent.unknown")}
          </dd>
        </div>
        <div>
          <dt>{t("components.canary")}</dt>
          <dd>{formatCanaryState(prediction)}</dd>
        </div>
        <div>
          <dt>{t("features.fallback")}</dt>
          <dd>{predictionFallbackLabel(prediction.fallbackReason)}</dd>
        </div>
        <div>
          <dt>{t("features.confidence")}</dt>
          <dd>{Math.round(prediction.confidence * PERCENT_SCALE)}%</dd>
        </div>
        <div>
          <dt>{t("features.modelVersionId")}</dt>
          <dd className="mono-value">{prediction.modelVersionId ?? t("aiAgent.unavailable")}</dd>
        </div>
        <div>
          <dt>{t("features.inputHash")}</dt>
          <dd className="mono-value">{prediction.inputHash || t("aiAgent.unavailable")}</dd>
        </div>
      </dl>
      <dl className="ml-model-metric-grid">
        <div>
          <dt>{t("features.failureRisk")}</dt>
          <dd>{formatPercentMetric(prediction.failureRiskScore ?? null)}</dd>
        </div>
        <div>
          <dt>{t("devices.anomalyScore")}</dt>
          <dd>{formatPercentMetric(prediction.anomalyScore)}</dd>
        </div>
        <div>
          <dt>{t("features.degradationScore")}</dt>
          <dd>{formatPercentMetric(prediction.degradationScore)}</dd>
        </div>
      </dl>
      <details className="ml-raw-details">
        <summary>{t("features.rawSignals")}</summary>
        <pre>{JSON.stringify(prediction.signals ?? [], null, SIGNALS_JSON_INDENT)}</pre>
      </details>
      <h3>{t("features.explanations")}</h3>
      <ul>
        {explanations.map((x, i) => (
          <li key={i}>{x}</li>
        ))}
      </ul>
      <h3>{t("features.recommendedActions")}</h3>
      <ul>
        {(prediction.recommendedActions ?? []).map((x, i) => (
          <li key={i}>{x}</li>
        ))}
      </ul>
    </section>
  );
}

function FailureRiskDetail({
  prediction,
  riskDrivers,
}: {
  prediction: PredictionResponse;
  riskDrivers: RiskDriverView[];
}) {
  const { t } = useTranslation();
  return (
    <section className="ml-failure-risk-panel" aria-label={t("features.failureRiskDetail")}>
      <div className="ml-risk-score">
        <span>
          {prediction.failureHorizonDays
            ? t("features.valueDayFailureRisk", { value0: prediction.failureHorizonDays })
            : t("features.failureRisk")}
        </span>
        <strong>{formatPercentMetric(prediction.failureRiskScore ?? null)}</strong>
        <small>
          <Trans
            i18nKey="features.confidence3"
            values={{
              value0: failureRiskBandLabel(prediction.failureRiskBand),
              value1: formatPercentMetric(prediction.confidence),
            }}
          />
        </small>
      </div>
      <dl className="ml-risk-context-grid">
        <div>
          <dt>{t("features.labelCoverage")}</dt>
          <dd>{formatPercentMetric(prediction.labelCoverage ?? null)}</dd>
        </div>
        <div>
          <dt>{t("features.trainingWindow")}</dt>
          <dd>{formatTrainingWindow(prediction.trainingDataWindow)}</dd>
        </div>
        <div>
          <dt>{t("features.modelOutput")}</dt>
          <dd>{t("features.separateFromAnomalyAndDegradationScores")}</dd>
        </div>
      </dl>
      <RiskDriversList drivers={riskDrivers} />
    </section>
  );
}

function RiskDriversList({ drivers }: { drivers: RiskDriverView[] }) {
  const { t } = useTranslation();
  if (drivers.length === 0) {
    return (
      <div className="empty-state">{t("features.noRiskDriversReturnedForThisPrediction")}</div>
    );
  }
  const maxContribution = Math.max(
    ...drivers.map((driver) => Math.abs(driver.contribution)),
    MIN_DRIVER_CONTRIBUTION_SCALE,
  );
  return (
    <div className="ml-risk-driver-list">
      <h3>{t("features.riskDrivers")}</h3>
      {drivers.map((driver) => {
        const width = Math.max(
          MIN_DRIVER_BAR_WIDTH_PERCENT,
          Math.round((Math.abs(driver.contribution) / maxContribution) * PERCENT_SCALE),
        );
        return (
          <article className="ml-risk-driver-row" key={`${driver.feature}-${driver.contribution}`}>
            <div>
              <strong>{humanizeFeatureName(driver.feature)}</strong>
              <span>
                <Trans
                  i18nKey="features.valueWeight"
                  values={{
                    value0: readableDriverDirection(driver.direction),
                    value1: formatDriverNumber(driver.value),
                    value2: formatDriverNumber(driver.weight),
                  }}
                />
              </span>
            </div>
            <div className="ml-risk-driver-impact">
              <span>{formatSignedMetric(driver.contribution)}</span>
              <i style={{ width: `${width}%` }} />
            </div>
          </article>
        );
      })}
    </div>
  );
}
