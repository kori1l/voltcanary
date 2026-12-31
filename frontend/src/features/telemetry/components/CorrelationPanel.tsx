import { signalTrendLabel } from "../model/telemetry.analytics";
import { useTranslation } from "react-i18next";
import { RelatedSignal } from "../model/telemetry.types";

export function CorrelationPanel({ relatedSignals }: { relatedSignals: RelatedSignal[] }) {
  const { t } = useTranslation();
  return (
    <section className="analysis-panel">
      <h3>{t("features.relatedSignals")}</h3>
      {relatedSignals.length > 0 ? (
        <ul className="related-signals">
          {relatedSignals.map((signal) => (
            <li key={signal.metricKey}>
              <strong>{signal.name}</strong>
              <span className={`correlation-pill correlation-${signal.correlation}`}>
                {signalTrendLabel(signal.correlation)}
              </span>
              <p>{signal.note}</p>
            </li>
          ))}
        </ul>
      ) : (
        <p className="muted-text">{t("features.noRelatedSignalsAreAvailable")}</p>
      )}
    </section>
  );
}
