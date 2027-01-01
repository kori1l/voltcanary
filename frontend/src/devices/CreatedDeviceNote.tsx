import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import type { DeviceSetupProgress } from "./createDeviceFlow";
import type { Device } from "./devicesApi";

/** Tells that the device exists already and which setup steps are complete. */
export function CreatedDeviceNote({
  progress,
  device,
}: {
  progress: DeviceSetupProgress;
  device: Device;
}) {
  const { t } = useTranslation();
  return (
    <div className="status-note">
      {t("devices.device")} {device.name} {t("devices.hasBeenCreatedRetryContinuesItsSetup")}{" "}
      <Link to={`/devices/${device.id}`}>{t("devices.openCreatedDevice")}</Link>
      <details>
        <summary>{t("devices.completedSteps")}</summary>
        <p>
          <Trans i18nKey="devices.device3" values={{ value0: device.id }} />
        </p>
        {progress.dataSource ? (
          <p>
            <Trans i18nKey="devices.source3" values={{ value0: progress.dataSource.id }} />
          </p>
        ) : null}
        {progress.simulationConfig ? <p>{t("devices.simulatorConfigurationSaved")}</p> : null}
      </details>
    </div>
  );
}
