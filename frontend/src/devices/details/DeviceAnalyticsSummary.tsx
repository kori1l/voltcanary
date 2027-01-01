import { useTranslation } from "react-i18next";
import { formatEnum } from "./deviceDetailsFormatting";
import { useDeviceInsights } from "./useDeviceInsights";
import { useDeviceAnalyticsWorkspace } from "./useDeviceAnalyticsWorkspace";

export function DeviceAnalyticsSummary({
  insights,
  risk,
}: {
  insights: ReturnType<typeof useDeviceInsights>;
  risk: ReturnType<typeof useDeviceAnalyticsWorkspace>["risk"];
}) {
  const { t } = useTranslation();
  const { predictionInsight, analyticsSummary, riskInsight } = insights;
  return (
    <div className="analytics-workbench-header">
      {predictionInsight ? (
        <section className={`panel prediction-hero prediction-hero-${predictionInsight.tone}`}>
          <div className="prediction-hero-head">
            <div>
              <span className="telemetry-eyebrow">{t("devices.prediction")}</span>
              <h2>{predictionInsight.title}</h2>
              <p>{predictionInsight.summary}</p>
            </div>
            <span className="prediction-confidence">{predictionInsight.confidence}</span>
          </div>
          <div className="prediction-score-grid">
            <article>
              <span>{t("devices.anomalyScore")}</span>
              <strong>{predictionInsight.anomalyScore}</strong>
            </article>
            <article>
              <span>{t("devices.degradation")}</span>
              <strong>{predictionInsight.degradationScore}</strong>
            </article>
            <article>
              <span>{t("devices.primarySignal")}</span>
              <strong>{predictionInsight.primarySignal}</strong>
            </article>
            <article>
              <span>{t("devices.model")}</span>
              <strong>{predictionInsight.modelVersion}</strong>
            </article>
          </div>
          <div className="prediction-evidence-grid">
            <div>
              <h3>{t("devices.evidence")}</h3>
              <ul className="compact-bullet-list">
                {predictionInsight.evidence.map((item) => (
                  <li key={item}>{item}</li>
                ))}
              </ul>
            </div>
            <div>
              <h3>{t("devices.nextCheck")}</h3>
              <p>{predictionInsight.nextCheck}</p>
            </div>
          </div>
        </section>
      ) : null}
      {analyticsSummary ? (
        <section className="panel analytics-score-panel">
          <div className="risk-score-card">
            <strong>
              {risk ? `${Math.round(risk.score)} / 100` : t("devices.riskUnavailable")}
            </strong>
            <span>
              {risk
                ? formatEnum(risk.level)
                : t("devices.valueHealth", { value0: formatEnum(analyticsSummary.healthStatus) })}
            </span>
          </div>
          <div className="analytics-score-reasons">
            <h3>{t("devices.mainReasons")}</h3>
            <ul className="plain-list compact-list">
              {(risk ? riskInsight.reasons : analyticsSummary.reasons).slice(0, 4).map((reason) => (
                <li key={reason}>{reason}</li>
              ))}
            </ul>
          </div>
        </section>
      ) : null}
    </div>
  );
}
