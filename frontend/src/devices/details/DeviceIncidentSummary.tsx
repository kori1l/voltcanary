import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";

export interface DeviceIncident {
  riskTone: string;
  riskLabel: string;
  title: string;
  eventCount: number;
  timeRangeLabel: string;
  peakValue: string;
  currentValue: string;
  conclusion: string;
}

interface DeviceIncidentSummaryProps {
  incident: DeviceIncident;
  isChecked: boolean;
  onChecked: () => void;
}

export function DeviceIncidentSummary({
  incident,
  isChecked,
  onChecked,
}: DeviceIncidentSummaryProps) {
  const { t } = useTranslation();
  return (
    <section className={`incident-summary incident-summary-${incident.riskTone}`}>
      <div>
        <div className="incident-title-row">
          <span className="status-pill">{incident.riskLabel}</span>
          <h2>{incident.title}</h2>
        </div>
        <p className="incident-metrics">
          <Trans
            i18nKey="devices.eventsInPeakCurrentValue"
            values={{
              value0: incident.eventCount,
              value1: incident.timeRangeLabel,
              value2: incident.peakValue,
              value3: incident.currentValue,
            }}
          />
        </p>
        <p className="incident-conclusion">{incident.conclusion}</p>
      </div>
      <div className="action-row">
        <Link className="ghost-button button-link" to="/alerts">
          {t("devices.viewAlerts")}
        </Link>
        <button className="primary-button" type="button" onClick={onChecked}>
          {isChecked ? t("devices.checked") : t("devices.markAsChecked")}
        </button>
      </div>
    </section>
  );
}
