import { codeLabel } from "../shared/codeLabel";
import { useMemo } from "react";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { SectionFeedback } from "../components/SectionFeedback";
import { ResourceStatus } from "../components/useSectionResource";
import {
  DeviceIcon,
  formatNumber,
  formatRelativeTime,
  getDeviceTone,
} from "./deviceInventoryPresentation";
import type { Device, Location } from "./devicesApi";
import type { useInventoryEvidence } from "./useInventoryEvidence";

const WITHOUT_LOCATION = "unassigned";

/** Device cards grouped by room, in the order of the location list. */
export function DeviceRoomBoard({
  devices,
  locations,
  locationById,
  typeByCode,
  evidence,
}: {
  devices: Device[];
  locations: Location[];
  locationById: ReadonlyMap<string, string>;
  typeByCode: ReadonlyMap<string, string>;
  evidence: ReturnType<typeof useInventoryEvidence>;
}) {
  const { t } = useTranslation();
  const { latestByDevice, riskByDevice } = evidence;
  const roomGroups = useMemo(() => {
    const orderedLocationIds = locations.map((location) => location.id);
    const groups = new Map<string, Device[]>();
    devices.forEach((device) => {
      const groupId = device.locationId || WITHOUT_LOCATION;
      groups.set(groupId, [...(groups.get(groupId) ?? []), device]);
    });

    return [...groups.entries()]
      .map(([locationId, roomDevices]) => ({
        locationId,
        name:
          locationId === WITHOUT_LOCATION
            ? t("features.noLocation")
            : (locationById.get(locationId) ?? t("maintenance.unknownLocation")),
        devices: roomDevices.sort((left, right) => left.name.localeCompare(right.name)),
        order:
          locationId === WITHOUT_LOCATION
            ? Number.MAX_SAFE_INTEGER
            : orderedLocationIds.indexOf(locationId),
      }))
      .sort((left, right) => left.order - right.order || left.name.localeCompare(right.name));
  }, [devices, locationById, locations, t]);
  return (
    <div className="room-device-board">
      {roomGroups.map((group) => (
        <section
          className="room-section"
          key={group.locationId}
          aria-labelledby={`room-${group.locationId}`}
        >
          <div className="room-section-header">
            <div>
              <h2 id={`room-${group.locationId}`}>{group.name}</h2>
              <span>
                <Trans i18nKey="pages.devices" values={{ value0: group.devices.length }} />
              </span>
            </div>
          </div>
          <div className="device-icon-grid">
            {group.devices.map((device) => {
              const latest = latestByDevice[device.id];
              const risk = riskByDevice[device.id];
              return (
                <div key={device.id}>
                  <Link className="device-icon-card" to={`/devices/${device.id}`} key={device.id}>
                    <span
                      className={`device-icon-frame device-icon-${getDeviceTone(device.type)}`}
                      aria-hidden="true"
                    >
                      <DeviceIcon type={device.type} />
                    </span>
                    <strong>{device.name}</strong>
                    <span className="device-card-type">
                      {codeLabel(device.type, typeByCode.get(device.type))}
                    </span>
                    <span className="device-card-status">{codeLabel(device.status)}</span>
                    <div className="device-card-signals">
                      <span
                        className={`status-pill status-pill-${risk?.level.toLowerCase() ?? "neutral"}`}
                      >
                        {risk
                          ? codeLabel(risk.level)
                          : !evidence.risk[device.id] ||
                              evidence.risk[device.id].status === ResourceStatus.LOADING
                            ? t("pages.riskPending")
                            : evidence.risk[device.id].status === ResourceStatus.EMPTY
                              ? t("pages.riskNotCalculated")
                              : t("devices.riskUnavailable")}
                      </span>
                      <span>
                        {latest?.readings.activePowerW !== undefined
                          ? `${formatNumber(latest.readings.activePowerW)} W`
                          : t("devices.noData")}
                      </span>
                    </div>
                    <span className="device-card-telemetry">
                      {latest
                        ? formatRelativeTime(latest.timestamp)
                        : !evidence.telemetry[device.id] ||
                            evidence.telemetry[device.id].status === ResourceStatus.LOADING
                          ? t("pages.telemetryPending")
                          : evidence.telemetry[device.id].status === ResourceStatus.EMPTY
                            ? t("devices.noReadings")
                            : t("pages.telemetryUnavailable")}
                    </span>
                  </Link>
                  {evidence.telemetry[device.id] ? (
                    <SectionFeedback
                      resource={evidence.telemetry[device.id]}
                      label={t("devices.telemetry3")}
                      context={device.name}
                      onRetry={() => void evidence.reloadTelemetry(device.id)}
                    />
                  ) : null}
                  {evidence.risk[device.id] ? (
                    <SectionFeedback
                      resource={evidence.risk[device.id]}
                      label={t("devices.risk")}
                      context={device.name}
                      onRetry={() => void evidence.reloadRisk(device.id)}
                    />
                  ) : null}
                </div>
              );
            })}
          </div>
        </section>
      ))}
    </div>
  );
}
