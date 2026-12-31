import { useTranslation } from "react-i18next";
import { DeviceSourceMode } from "./createDeviceFlow";
import { LocationChoice } from "./deviceContract";
import { formatEnum } from "./deviceInventoryPresentation";
import type { useDeviceCreation } from "./useDeviceCreation";

/** Wizard step that summarizes the device before it is created. */
export function DeviceWizardReview({
  creation,
}: {
  creation: ReturnType<typeof useDeviceCreation>;
}) {
  const { t } = useTranslation();
  const {
    selectedLocationId,
    newLocationName,
    name,
    type,
    sourceMode,
    locationMode,
    locationById,
    typeByCode,
    selectedPreset,
    sourceIdPreview,
  } = creation;
  return (
    <div className="wizard-panel wizard-review">
      <dl>
        <div>
          <dt>{t("devices.device")}</dt>
          <dd>
            {name || t("devices.unnamedDevice")} - {typeByCode.get(type) ?? formatEnum(type)}
          </dd>
        </div>
        <div>
          <dt>{t("devices.location")}</dt>
          <dd>
            {locationMode === LocationChoice.NEW
              ? newLocationName.trim()
              : locationById.get(selectedLocationId) || t("devices.noLocationSelected")}
          </dd>
        </div>
        <div>
          <dt>{t("devices.telemetry")}</dt>
          <dd>
            {sourceMode === DeviceSourceMode.SIMULATOR
              ? t("devices.valueDemoSource", { value0: selectedPreset.label })
              : sourceMode === DeviceSourceMode.MQTT
                ? t("devices.mqttSensor")
                : t("devices.smartPlugApi")}
          </dd>
        </div>
        <div>
          <dt>{t("devices.sourceId")}</dt>
          <dd>{sourceIdPreview}</dd>
        </div>
      </dl>
    </div>
  );
}
