import { Trans, useTranslation } from "react-i18next";
import { SectionFeedback } from "../components/SectionFeedback";
import { SimulationProfile } from "../simulation/simulationContract";
import { SimulatorStatusIcon } from "../simulation/SimulatorStatusIcon";
import { DeviceSourceMode } from "./createDeviceFlow";
import { BuiltInDeviceType } from "./deviceContract";
import type { useDeviceCreation } from "./useDeviceCreation";

/** Wizard step that selects the telemetry source and its demo settings. */
export function DeviceWizardSource({
  creation,
}: {
  creation: ReturnType<typeof useDeviceCreation>;
}) {
  const { t } = useTranslation();
  const {
    type,
    metadataText,
    setMetadataText,
    sourceId,
    setSourceId,
    sourceMode,
    setSourceMode,
    demoProfile,
    setDemoProfile,
    demoPreset,
    setDemoPreset,
    startDemoImmediately,
    setStartDemoImmediately,
    setupProgress,
    presetResource,
    demoPresetOptions,
    selectedPreset,
  } = creation;
  return (
    <div className="wizard-panel">
      <div className="source-choice-grid">
        <button
          className={
            sourceMode === DeviceSourceMode.API
              ? "source-choice source-choice-active"
              : "source-choice"
          }
          type="button"
          disabled={Boolean(setupProgress.current.dataSource)}
          onClick={() => setSourceMode(DeviceSourceMode.API)}
        >
          <Trans
            i18nKey="devices.smartPlugApiRestTelemetrySourceForMetersPlugs"
            components={{ part0: <strong />, part1: <span /> }}
          />
        </button>
        <button
          className={
            sourceMode === DeviceSourceMode.MQTT
              ? "source-choice source-choice-active"
              : "source-choice"
          }
          type="button"
          disabled={Boolean(setupProgress.current.dataSource)}
          onClick={() => setSourceMode(DeviceSourceMode.MQTT)}
        >
          <Trans
            i18nKey="devices.mqttSensorMqttTelemetrySourceForGatewayAndSensor"
            components={{ part0: <strong />, part1: <span /> }}
          />
        </button>
        <button
          className={
            sourceMode === DeviceSourceMode.SIMULATOR
              ? "source-choice source-choice-active"
              : "source-choice"
          }
          type="button"
          disabled={Boolean(setupProgress.current.dataSource)}
          onClick={() => setSourceMode(DeviceSourceMode.SIMULATOR)}
        >
          <strong>
            {t("devices.simulatorDemoSource")} <SimulatorStatusIcon resource={presetResource} />
          </strong>
          <span>{t("devices.createsSimulatorTelemetryWithoutEditingYamlFirst")}</span>
        </button>
      </div>

      {sourceMode === DeviceSourceMode.SIMULATOR ? (
        <div className="demo-source-panel">
          <SectionFeedback
            resource={presetResource}
            label={t("devices.simulationPresets")}
            onRetry={() => void presetResource.retry()}
          />
          <div className="form-grid-two">
            <label>
              {t("devices.demoProfile")}{" "}
              <select
                disabled={Boolean(setupProgress.current.simulationConfig)}
                value={demoProfile}
                onChange={(event) => setDemoProfile(event.target.value)}
              >
                {type === BuiltInDeviceType.VEHICLE ? (
                  <option value={SimulationProfile.VEHICLE_GPS}>{t("devices.vehicleGps")}</option>
                ) : (
                  <>
                    <option value={SimulationProfile.FRIDGE}>{t("devices.fridge")}</option>
                    <option value={SimulationProfile.GENERIC_APPLIANCE}>
                      {t("devices.genericAppliance")}
                    </option>
                  </>
                )}
              </select>
            </label>
            <label>
              {t("devices.preset")}{" "}
              <select
                disabled={Boolean(setupProgress.current.simulationConfig)}
                value={demoPreset}
                onChange={(event) => setDemoPreset(event.target.value)}
              >
                {demoPresetOptions.map((preset) => (
                  <option value={preset.value} key={preset.value}>
                    {preset.label}
                  </option>
                ))}
              </select>
            </label>
          </div>
          <div className="status-note">
            {selectedPreset.detail}{" "}
            {type === BuiltInDeviceType.VEHICLE
              ? "GPS coordinates, speed and course · City loop · 5 seconds · 30 minutes · 36 km/h. Adjust the saved configuration in Demo Tools."
              : t("devices.expectedMetricsIncludeActivePowerVoltageCurrentAndAccumulatedEnergy")}
          </div>
          <label className="checkbox-row">
            <input
              type="checkbox"
              checked={startDemoImmediately}
              onChange={(event) => setStartDemoImmediately(event.target.checked)}
            />{" "}
            {t("devices.startTelemetryAfterCreation")}
          </label>
        </div>
      ) : null}

      <details className="assistant-advanced">
        <summary>{t("devices.advanced")}</summary>
        <label>
          {t("devices.telemetrySourceId")}{" "}
          <input
            disabled={Boolean(setupProgress.current.dataSource)}
            value={sourceId}
            onChange={(event) => setSourceId(event.target.value)}
            placeholder={t("devices.autoGenerated")}
          />
        </label>
        <label>
          {t("devices.metadataJson")}{" "}
          <textarea
            disabled={Boolean(setupProgress.current.device)}
            className="small-textarea"
            value={metadataText}
            onChange={(event) => setMetadataText(event.target.value)}
          />
        </label>
      </details>
    </div>
  );
}
