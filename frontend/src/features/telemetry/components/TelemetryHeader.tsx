import { Trans, useTranslation } from "react-i18next";
import { DeviceHealth } from "../model/telemetry.types";
import { formatShortDateTime } from "../model/telemetry.utils";
import { StatusBadge } from "./StatusBadge";

export function TelemetryHeader({
  health,
  selectedRangeLabel,
}: {
  health: DeviceHealth;
  selectedRangeLabel: string;
}) {
  const { t } = useTranslation();
  return (
    <div className="telemetry-monitor-header">
      <div>
        <span className="telemetry-eyebrow">{t("features.telemetryMonitoring")}</span>
        <div className="telemetry-monitor-title">
          <h2>{t("features.deviceHealth")}</h2>
          <StatusBadge status={health.status} />
        </div>
        <p>{health.reason}</p>
      </div>
      <div className="telemetry-health-meta">
        <span>
          <Trans
            i18nKey="features.lastSample2"
            values={{
              value0: health.lastSampleAt
                ? formatShortDateTime(health.lastSampleAt)
                : t("devices.noData"),
            }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.dataQuality"
            values={{ value0: health.dataQuality }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.activeAlerts2"
            values={{ value0: health.activeAlertsCount }}
            components={{ part0: <strong /> }}
          />
        </span>
        <span>
          <Trans
            i18nKey="features.range3"
            values={{ value0: selectedRangeLabel }}
            components={{ part0: <strong /> }}
          />
        </span>
      </div>
    </div>
  );
}
