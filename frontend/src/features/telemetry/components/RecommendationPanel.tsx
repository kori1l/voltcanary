import { useTranslation } from "react-i18next";
export function RecommendationPanel({
  summary,
  possibleCause,
  recommendedAction,
}: {
  summary?: string;
  possibleCause?: string;
  recommendedAction?: string;
}) {
  const { t } = useTranslation();
  return (
    <section className="analysis-panel recommendation-analysis">
      <h3>{t("features.analysis")}</h3>
      <p>{summary ?? t("features.noAnalysisIsAvailableForTheSelectedEvent")}</p>
      {possibleCause ? (
        <div>
          <strong>{t("features.likelyReason")}</strong>
          <span>{possibleCause}</span>
        </div>
      ) : null}
      {recommendedAction ? (
        <div>
          <strong>{t("devices.recommendedAction")}</strong>
          <span>{recommendedAction}</span>
        </div>
      ) : null}
    </section>
  );
}
