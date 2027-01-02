import { codeLabel } from "../../shared/codeLabel";
import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { Device } from "../devicesApi";
import { LatestTelemetry } from "../../telemetry/telemetryApi";
import { RiskResponse } from "../../analytics/analyticsApi";
import { TimeDisplay } from "../../components/TimeDisplay";
import { useEvidenceClock } from "../../components/useEvidenceClock";
export function DeviceOverview({
  device,
  latest,
  risk,
}: {
  device: Device;
  latest: LatestTelemetry | null;
  risk: RiskResponse | null;
}) {
  const { t } = useTranslation();
  useEvidenceClock();
  const fresh =
    latest &&
    Date.now() - Date.parse(latest.timestamp) < 300_000 &&
    Date.parse(latest.timestamp) <= Date.now() + 60_000;
  return (
    <section className="panel form-stack">
      <h2>{t("devices.currentEvidence")}</h2>
      <dl className="metadata-list">
        <div>
          <dt>{t("devices.registration")}</dt>
          <dd>{codeLabel(device.status)}</dd>
        </div>
        <div>
          <dt>{t("devices.telemetryFreshness")}</dt>
          <dd>
            {latest
              ? fresh
                ? t("devices.recentSample")
                : t("devices.oldSample")
              : t("aiAgent.unavailable")}
          </dd>
        </div>
        <div>
          <dt>{t("devices.lastMeasurement")}</dt>
          <dd>{latest ? <TimeDisplay value={latest.timestamp} /> : t("aiAgent.unavailable")}</dd>
        </div>
        <div>
          <dt>{t("devices.inferredRisk")}</dt>
          <dd>
            {risk
              ? `${codeLabel(risk.level)} · ${risk.score} / 100`
              : t("devices.unavailableNoRiskEvidence")}
          </dd>
        </div>
      </dl>
      <p>
        {latest
          ? t("devices.reviewMeasuredSignalsThenCompareAnalyticsAndItsConfidenceBefore")
          : t("devices.checkTheConfiguredSourceAndSenderDeviceRegistrationAloneDoes")}
      </p>
      <div className="action-row">
        <Link to={`?tab=${latest ? "telemetry" : "configuration"}`}>
          {latest ? t("devices.reviewTelemetry") : t("devices.checkDataSource")}
        </Link>
        <Link to="?tab=analytics">{t("devices.reviewAnalytics")}</Link>
        <Link to="?tab=alerts">{t("devices.reviewIncidents")}</Link>
      </div>
    </section>
  );
}
