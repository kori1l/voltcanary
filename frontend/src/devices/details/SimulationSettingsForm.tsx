import { SimulationProfile } from "../../simulation/simulationContract";
import { useTranslation } from "react-i18next";
import { DurationInput } from "./DurationInput";
import { SimulationSettings } from "./simulationYaml";

export function SimulationSettingsForm({
  settings,
  profile,
  onChange,
}: {
  settings: SimulationSettings;
  profile: string;
  onChange: (field: keyof SimulationSettings, value: string | boolean) => void;
}) {
  const { t } = useTranslation();
  return (
    <section className="sim-config-form" aria-label={t("devices.simulationSettings")}>
      <div className="sim-form-section">
        <h3>{t("devices.deviceSignal")}</h3>
        <div className="sim-form-grid">
          <label>
            {t("devices.simulatorName")}{" "}
            <input
              value={settings.name}
              onChange={(event) => onChange("name", event.target.value)}
            />
          </label>
          <label>
            {t("devices.sourceId")}{" "}
            <input
              value={settings.sourceId}
              onChange={(event) => onChange("sourceId", event.target.value)}
            />
          </label>
          <label>
            {t("devices.interval")}{" "}
            <DurationInput
              value={settings.interval}
              onChange={(value) => onChange("interval", value)}
            />
          </label>
          <label>
            {t("devices.duration")}{" "}
            <DurationInput
              value={settings.duration}
              onChange={(value) => onChange("duration", value)}
            />
          </label>
          <label>
            {t("devices.speed")}{" "}
            <input
              disabled={profile === SimulationProfile.VEHICLE_GPS}
              type="number"
              step="0.1"
              value={settings.speed}
              onChange={(event) => onChange("speed", event.target.value)}
            />
          </label>
        </div>
      </div>
      {profile === SimulationProfile.VEHICLE_GPS ? (
        <div className="sim-form-section">
          <h3>{t("devices.gpsMovement")}</h3>
          <p>{t("devices.cityLoopBelgradeStraightSegments")}</p>
          <label>
            {t("devices.physicalSpeedKmH")}
            <input
              type="number"
              min="1"
              max="120"
              value={settings.gpsSpeedKmh}
              onChange={(event) => onChange("gpsSpeedKmh", event.target.value)}
            />
          </label>
        </div>
      ) : null}
      <div hidden={profile === SimulationProfile.VEHICLE_GPS} className="sim-form-section">
        <h3>{t("devices.normalBehavior")}</h3>
        <div className="sim-form-grid">
          <label>
            {t("devices.voltage")}{" "}
            <input
              type="number"
              step="0.1"
              value={settings.voltageV}
              onChange={(event) => onChange("voltageV", event.target.value)}
            />
          </label>
          <label>
            {t("devices.signalRssi")}{" "}
            <input
              type="number"
              step="1"
              value={settings.rssi}
              onChange={(event) => onChange("rssi", event.target.value)}
            />
          </label>
          <label>
            {t("devices.idlePower")}{" "}
            <input
              type="number"
              step="0.1"
              value={settings.idlePowerW}
              onChange={(event) => onChange("idlePowerW", event.target.value)}
            />
          </label>
          <label>
            {t("devices.activePower")}{" "}
            <input
              type="number"
              step="0.1"
              value={settings.activePowerW}
              onChange={(event) => onChange("activePowerW", event.target.value)}
            />
          </label>
          <label>
            {t("devices.activeNoise")}{" "}
            <input
              type="number"
              step="0.1"
              value={settings.activeNoiseW}
              onChange={(event) => onChange("activeNoiseW", event.target.value)}
            />
          </label>
        </div>
      </div>
      <div hidden={profile === SimulationProfile.VEHICLE_GPS} className="sim-form-section">
        <h3>{t("devices.cycleTiming")}</h3>
        <div className="sim-form-grid">
          <label>
            {t("devices.onMin")}{" "}
            <DurationInput value={settings.onMin} onChange={(value) => onChange("onMin", value)} />
          </label>
          <label>
            {t("devices.onMax")}{" "}
            <DurationInput value={settings.onMax} onChange={(value) => onChange("onMax", value)} />
          </label>
          <label>
            {t("devices.offMin")}{" "}
            <DurationInput
              value={settings.offMin}
              onChange={(value) => onChange("offMin", value)}
            />
          </label>
          <label>
            {t("devices.offMax")}{" "}
            <DurationInput
              value={settings.offMax}
              onChange={(value) => onChange("offMax", value)}
            />
          </label>
        </div>
      </div>
      <div
        hidden={profile === SimulationProfile.VEHICLE_GPS}
        className="sim-form-section sim-anomaly-section"
      >
        <h3>{t("devices.anomalies")}</h3>
        <div className="sim-anomaly-grid">
          <article>
            <label className="sim-toggle">
              <input
                type="checkbox"
                checked={settings.powerSpikeEnabled}
                onChange={(event) => onChange("powerSpikeEnabled", event.target.checked)}
              />{" "}
              {t("devices.powerSpike")}
            </label>
            <label>
              {t("devices.startAfter")}{" "}
              <DurationInput
                value={settings.powerSpikeAfter}
                onChange={(value) => onChange("powerSpikeAfter", value)}
              />
            </label>
            <label>
              {t("devices.duration")}{" "}
              <DurationInput
                value={settings.powerSpikeDuration}
                onChange={(value) => onChange("powerSpikeDuration", value)}
              />
            </label>
            <label>
              {t("devices.spikePower")}{" "}
              <input
                type="number"
                value={settings.powerSpikeWatts}
                onChange={(event) => onChange("powerSpikeWatts", event.target.value)}
              />
            </label>
          </article>
          <article>
            <label className="sim-toggle">
              <input
                type="checkbox"
                checked={settings.offlineEnabled}
                onChange={(event) => onChange("offlineEnabled", event.target.checked)}
              />{" "}
              {t("devices.offlineWindow")}
            </label>
            <label>
              {t("devices.startAfter")}{" "}
              <DurationInput
                value={settings.offlineAfter}
                onChange={(value) => onChange("offlineAfter", value)}
              />
            </label>
            <label>
              {t("devices.duration")}{" "}
              <DurationInput
                value={settings.offlineDuration}
                onChange={(value) => onChange("offlineDuration", value)}
              />
            </label>
          </article>
          <article>
            <label className="sim-toggle">
              <input
                type="checkbox"
                checked={settings.growthEnabled}
                onChange={(event) => onChange("growthEnabled", event.target.checked)}
              />{" "}
              {t("devices.consumptionGrowth")}
            </label>
            <label>
              {t("devices.startAfter")}{" "}
              <DurationInput
                value={settings.growthAfter}
                onChange={(value) => onChange("growthAfter", value)}
              />
            </label>
            <label>
              {t("devices.growthPercent")}{" "}
              <input
                type="number"
                value={settings.growthPercent}
                onChange={(event) => onChange("growthPercent", event.target.value)}
              />
            </label>
            <label>
              {t("devices.rampDuration")}{" "}
              <DurationInput
                value={settings.growthRamp}
                onChange={(value) => onChange("growthRamp", value)}
              />
            </label>
          </article>
        </div>
      </div>
    </section>
  );
}
