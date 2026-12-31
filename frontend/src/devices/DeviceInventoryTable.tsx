import { ResourceStatus } from "../components/useSectionResource";
import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { Device } from "./devicesApi";
import { LatestTelemetry } from "../telemetry/telemetryApi";
import { RiskResponse } from "../analytics/analyticsApi";
import { TimeDisplay } from "../components/TimeDisplay";
import { formatEnum } from "./details/deviceDetailsFormatting";
import { SectionFeedback } from "../components/SectionFeedback";
import type { useInventoryEvidence } from "./useInventoryEvidence";
export function DeviceInventoryTable({
  devices,
  locationById,
  typeByCode,
  latestByDevice,
  riskByDevice,
  evidence,
}: {
  devices: Device[];
  locationById: Map<string, string>;
  typeByCode: Map<string, string>;
  latestByDevice: Record<string, LatestTelemetry | null>;
  riskByDevice: Record<string, RiskResponse | null>;
  evidence: ReturnType<typeof useInventoryEvidence>;
}) {
  const { t } = useTranslation();
  return (
    <div
      className="console-table-region inventory-table"
      role="region"
      aria-label={t("devices.deviceInventory")}
      tabIndex={0}
    >
      <table>
        <thead>
          <tr>
            <th>{t("devices.device")}</th>
            <th>{t("devices.location")}</th>
            <th>{t("devices.type")}</th>
            <th>{t("devices.registration")}</th>
            <th>{t("devices.lastTelemetry")}</th>
            <th>{t("devices.risk2")}</th>
          </tr>
        </thead>
        <tbody>
          {devices.map((device) => {
            const latest = latestByDevice[device.id],
              risk = riskByDevice[device.id];
            return (
              <tr key={device.id}>
                <td data-label={t("devices.device")}>
                  <Link to={`/devices/${device.id}`}>{device.name}</Link>
                </td>
                <td data-label={t("devices.location")}>
                  {locationById.get(device.locationId ?? "") ?? t("devices.unassigned")}
                </td>
                <td data-label={t("devices.type")}>
                  {typeByCode.get(device.type) ?? formatEnum(device.type)}
                </td>
                <td data-label={t("devices.registration")}>{formatEnum(device.status)}</td>
                <td data-label={t("devices.lastTelemetry")}>
                  {latest ? (
                    <TimeDisplay value={latest.timestamp} />
                  ) : !evidence.telemetry[device.id] ||
                    evidence.telemetry[device.id].status === ResourceStatus.LOADING ? (
                    t("devices.pendingTelemetry")
                  ) : evidence.telemetry[device.id].status === ResourceStatus.EMPTY ? (
                    t("devices.noReadings")
                  ) : (
                    t("aiAgent.unavailable")
                  )}
                  {evidence.telemetry[device.id] ? (
                    <SectionFeedback
                      resource={evidence.telemetry[device.id]}
                      label={t("devices.telemetry3")}
                      context={device.name}
                      onRetry={() => void evidence.reloadTelemetry(device.id)}
                    />
                  ) : null}
                </td>
                <td data-label={t("devices.risk2")}>
                  {risk
                    ? `${formatEnum(risk.level)} · ${risk.score} / 100`
                    : !evidence.risk[device.id] ||
                        evidence.risk[device.id].status === ResourceStatus.LOADING
                      ? t("devices.pendingRisk")
                      : evidence.risk[device.id].status === ResourceStatus.EMPTY
                        ? t("devices.notCalculated")
                        : t("aiAgent.unavailable")}
                  {evidence.risk[device.id] ? (
                    <SectionFeedback
                      resource={evidence.risk[device.id]}
                      label={t("devices.risk")}
                      context={device.name}
                      onRetry={() => void evidence.reloadRisk(device.id)}
                    />
                  ) : null}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
