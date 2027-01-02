import { codeLabel } from "../../shared/codeLabel";
import { SimulationProfile, SimulationProtocol } from "../../simulation/simulationContract";
import { SimulationRunStatus } from "../../simulation/simulationApi";
import { Trans, useTranslation } from "react-i18next";
import { SimulatorStatusIcon } from "../../simulation/SimulatorStatusIcon";
import { VehicleRouteEditor } from "../../vehicles/VehicleRouteEditor";
import { formatShortDateTime } from "./deviceDetailsFormatting";
import { SimulationSettingsForm } from "./SimulationSettingsForm";
import { DeviceMetricCard as Metric } from "./DeviceMetricCard";
import { useDeviceSimulationWorkspace } from "./useDeviceSimulationWorkspace";

export function DeviceSimulationPanel({
  simulation,
}: {
  simulation: ReturnType<typeof useDeviceSimulationWorkspace>;
}) {
  const { t } = useTranslation();
  const {
    simulationConfig,
    simulationStatus,
    simulationRuns,
    simulationYaml,
    setSimulationYaml,
    simulationProfile,
    simulationProtocol,
    simulationMessage,
    simulationValidation,
    isSimulationBusy,
    simulationSettings,
    validateYaml,
    saveYaml,
    updateSimulationField,
    changeSimulationProfile,
    changeSimulationProtocol,
    toggleSimulation,
    resetYamlTemplate,
  } = simulation;
  return (
    <section className="panel simulation-panel">
      {simulationProfile === SimulationProfile.VEHICLE_GPS ? (
        <VehicleRouteEditor yaml={simulationYaml} onChange={setSimulationYaml} />
      ) : null}
      {simulation.confirmationDialog}
      <p className="status-note">
        <Trans
          i18nKey="devices.configurationRuntimeLoadingAPresetDoesNotStartA"
          values={{
            value0: simulation.hasUnsavedSimulation
              ? t("devices.unsavedDraft")
              : simulationConfig
                ? t("devices.saved")
                : t("aiAgent.unavailable"),
            value1: simulationStatus ? codeLabel(simulationStatus.status) : t("aiAgent.unknown"),
          }}
        />
      </p>
      {simulationConfig ? (
        <div className="form-stack">
          <label>
            {t("devices.scenarioPreset")}{" "}
            <select
              value={simulation.simulationPreset}
              onChange={(event) => simulation.setSimulationPreset(event.target.value)}
            >
              {simulation.simulationPresets.map((preset) => (
                <option key={preset.id} value={preset.id}>
                  {preset.name}
                </option>
              ))}
            </select>
          </label>
          <p>
            {simulation.simulationPresets.find(
              (preset) => preset.id === simulation.simulationPreset,
            )?.description ?? t("devices.presetsUnavailable")}
          </p>
          <button
            type="button"
            className="ghost-button"
            disabled={isSimulationBusy || !simulation.simulationPresets.length}
            onClick={() => void simulation.applyPreset()}
          >
            {t("devices.loadPresetAsDraft")}
          </button>
        </div>
      ) : null}
      <div className="section-header">
        <div>
          <h2>
            {t("devices.demoTools")} <SimulatorStatusIcon resource={simulation.presetResource} />
          </h2>
          <p>
            {simulationConfig
              ? t("devices.valueValueVersionValue", {
                  value0: codeLabel(simulationConfig.profile),
                  value1: codeLabel(simulationConfig.status),
                  value2: simulationConfig.yamlVersion,
                })
              : t("devices.noSimulationConfigExistsForThisDevice")}
          </p>
        </div>
        <div className="action-row">
          <button
            type="button"
            className="ghost-button"
            onClick={() => void simulation.presetResource.retry()}
            disabled={simulation.presetResource.refreshing}
          >
            {simulation.presetResource.error
              ? t("devices.retrySimulator")
              : t("devices.checkSimulator")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={() => void validateYaml()}
            disabled={!simulationConfig || isSimulationBusy}
          >
            {t("devices.validateYaml")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={() => void saveYaml()}
            disabled={!simulationConfig || isSimulationBusy || !simulationValidation.valid}
          >
            {t("devices.saveConfig")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={() => void resetYamlTemplate()}
            disabled={!simulationConfig || isSimulationBusy}
          >
            {t("devices.resetTemplate")}
          </button>
          <button
            className="primary-button"
            type="button"
            onClick={() => void toggleSimulation()}
            disabled={!simulationConfig || isSimulationBusy || !simulationValidation.valid}
          >
            {simulationStatus?.status === SimulationRunStatus.RUNNING
              ? t("devices.stop")
              : t("devices.start")}
          </button>
        </div>
      </div>
      {simulationMessage ? <div className="status-note">{simulationMessage}</div> : null}
      {simulationConfig ? (
        <div
          className={
            simulationValidation.valid
              ? "status-note validation-note validation-note-ok"
              : "status-note validation-note validation-note-error"
          }
        >
          {simulationValidation.message}
        </div>
      ) : null}
      {simulationConfig ? (
        <>
          <section className="metric-grid">
            <Metric
              label={t("devices.status")}
              valueText={
                simulationStatus ? codeLabel(simulationStatus.status) : t("aiAgent.unknown")
              }
            />
            <Metric label={t("devices.protocol")} valueText={simulationConfig.protocol} />
            <Metric
              label={t("devices.generatedPoints")}
              value={simulationStatus?.generatedPoints ?? 0}
              unit=""
            />
            <Metric
              label={t("devices.started")}
              valueText={
                simulationStatus?.startedAt
                  ? formatShortDateTime(simulationStatus.startedAt)
                  : t("devices.notRunning")
              }
            />
          </section>
          <div className="simulation-control-grid">
            <label>
              {t("devices.profile")}{" "}
              <select
                value={simulationProfile}
                onChange={(event) => changeSimulationProfile(event.target.value)}
              >
                {(simulationProfile === SimulationProfile.VEHICLE_GPS
                  ? [SimulationProfile.VEHICLE_GPS]
                  : [
                      SimulationProfile.GENERIC_APPLIANCE,
                      SimulationProfile.FRIDGE,
                      SimulationProfile.AIR_CONDITIONER,
                      SimulationProfile.BOILER,
                      SimulationProfile.PUMP,
                      SimulationProfile.HEATER,
                    ]
                ).map((profile) => (
                  <option value={profile} key={profile}>
                    {codeLabel(profile)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("devices.protocol")}{" "}
              <select
                disabled={simulationProfile === SimulationProfile.VEHICLE_GPS}
                value={simulationProtocol}
                onChange={(event) => changeSimulationProtocol(event.target.value)}
              >
                <option value={SimulationProtocol.HTTP}>{t("devices.http")}</option>
                <option value={SimulationProtocol.MQTT}>{t("devices.mqtt")}</option>
              </select>
            </label>
          </div>
          <SimulationSettingsForm
            settings={simulationSettings}
            profile={simulationProfile}
            onChange={updateSimulationField}
          />
          <details className="advanced-yaml">
            <summary>{t("devices.advancedYaml")}</summary>
            <textarea
              className="yaml-editor"
              value={simulationYaml}
              onChange={(event) => setSimulationYaml(event.target.value)}
              spellCheck={false}
            />
          </details>
          <div className="run-history">
            <h3>{t("devices.runHistory")}</h3>
            <div className="button-row" aria-label={t("devices.runHistoryPages")}>
              <button
                type="button"
                disabled={
                  simulation.simulationHistory.loading || simulation.simulationHistory.page === 0
                }
                onClick={() =>
                  simulation.simulationHistory.selectPage(simulation.simulationHistory.page - 1)
                }
              >
                {t("devices.previous")}
              </button>
              <span>
                <Trans
                  i18nKey="devices.pageOf"
                  values={{
                    value0: simulation.simulationHistory.page + 1,
                    value1: Math.max(1, simulation.simulationHistory.totalPages),
                  }}
                />
              </span>
              <button
                type="button"
                disabled={
                  simulation.simulationHistory.loading ||
                  simulation.simulationHistory.page + 1 >= simulation.simulationHistory.totalPages
                }
                onClick={() =>
                  simulation.simulationHistory.selectPage(simulation.simulationHistory.page + 1)
                }
              >
                {t("devices.next")}
              </button>
            </div>
            {simulationRuns.length > 0 ? (
              <ul className="plain-list compact-list">
                {simulationRuns.map((run) => (
                  <li key={run.runId ?? `${run.startedAt}-${run.status}`}>
                    <strong>{codeLabel(run.status)}</strong>
                    <span>
                      <Trans
                        i18nKey="devices.points2"
                        values={{
                          value0: run.generatedPoints,
                          value1: run.startedAt
                            ? formatShortDateTime(run.startedAt)
                            : t("devices.noStartTime"),
                        }}
                      />
                    </span>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="muted-text">{t("devices.noRunsYet")}</p>
            )}
          </div>
        </>
      ) : (
        <div className="empty-state">
          <strong>{t("devices.noSimulatorAttached")}</strong>
          <span>{t("devices.createADeviceWithDataSourceSimulatorToManageRuns")}</span>
        </div>
      )}
    </section>
  );
}
