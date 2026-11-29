import { Trans, useTranslation } from "react-i18next";
import { formatEnum, locationLabel } from "./deviceInventoryPresentation";
import { DeviceWizardBasics } from "./DeviceWizardBasics";
import { Link } from "react-router-dom";
import { Dialog, DialogClose } from "../components/Dialog";
import { EntitySelector } from "../components/EntitySelector";
import { SectionFeedback } from "../components/SectionFeedback";
import { SimulatorStatusIcon } from "../simulation/SimulatorStatusIcon";
import { DeviceActivationSummary, activationRoute } from "./DeviceActivationSummary";
import { DeviceSetupReconciliation } from "./DeviceSetupReconciliation";

import { useDeviceCreation, type DeviceCreationProps } from "./useDeviceCreation";

export function DeviceCreationWizard(props: DeviceCreationProps) {
  const { t } = useTranslation();
  const {
    confirmation,
    navigate,
    isSubmitting,
    completedSetup,
    selectedLocationId,
    setSelectedLocationId,
    newLocationName,
    setNewLocationName,
    newLocationParentId,
    setNewLocationParentId,
    newLocationBuilding,
    setNewLocationBuilding,
    newLocationFloor,
    setNewLocationFloor,
    newLocationRoom,
    setNewLocationRoom,
    newLocationZone,
    setNewLocationZone,
    newLocationTags,
    setNewLocationTags,
    name,
    setName,
    type,
    setType,
    manufacturer,
    setManufacturer,
    model,
    setModel,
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
    wizardStep,
    setWizardStep,
    setupProgress,
    setSetupRevision,
    createdLocation,
    setupError,
    setSetupError,
    locationMode,
    setLocationMode,
    isCreateOpen,
    setIsCreateOpen,
    presetResource,
    locationById,
    typeByCode,
    demoPresetOptions,
    selectedPreset,
    sourceIdPreview,
    canAdvanceWizard,
    saveSetupCheckpoint,
    recovery,
    restoringSetup,
    restoreFailed,
    openCreateWizard,
    resetCreateForm,
    onSubmit,
    wizardSteps,
  } = useDeviceCreation(props);
  const { referencesReady, deviceTypes, locations, locationOptions } = props;
  return (
    <>
      {confirmation.dialog}
      <button
        className="primary-button"
        type="button"
        disabled={!referencesReady || restoringSetup}
        onClick={openCreateWizard}
      >
        {t("devices.addDevice")}
      </button>
      {isCreateOpen ? (
        <Dialog
          key={completedSetup ? "complete" : "draft"}
          title={completedSetup ? t("devices.deviceRegistered") : t("devices.addDevice")}
          onClose={() => {
            setIsCreateOpen(false);
            if (
              completedSetup ||
              (!setupProgress.current.device &&
                !setupProgress.current.unknownStage &&
                !restoreFailed)
            )
              resetCreateForm();
          }}
          guardChanges={!completedSetup}
          busy={isSubmitting}
          footer={
            <>
              <DialogClose />
              {!completedSetup && wizardStep > 0 ? (
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => setWizardStep((current) => Math.max(current - 1, 0))}
                  disabled={
                    isSubmitting ||
                    Boolean(setupProgress.current.unknownStage) ||
                    (Boolean(setupProgress.current.device) && wizardStep <= 2)
                  }
                >
                  {t("devices.back")}
                </button>
              ) : null}
              {completedSetup ? (
                <button
                  className="primary-button"
                  type="button"
                  onClick={() => {
                    const destination = activationRoute(
                      completedSetup.device.id,
                      completedSetup.dataSource.id,
                    );
                    setIsCreateOpen(false);
                    resetCreateForm();
                    navigate(destination);
                  }}
                >
                  {t("devices.doneOpenActivation")}
                </button>
              ) : (
                <button
                  className="primary-button"
                  type="submit"
                  form="create-device-form"
                  disabled={
                    isSubmitting ||
                    restoringSetup ||
                    restoreFailed ||
                    Boolean(setupProgress.current.unknownStage) ||
                    !canAdvanceWizard
                  }
                >
                  {isSubmitting
                    ? "Adding..."
                    : setupProgress.current.device
                      ? t("devices.resumeSetup")
                      : wizardStep === wizardSteps.length - 1
                        ? t("devices.addDevice")
                        : "Next"}
                </button>
              )}
            </>
          }
        >
          {completedSetup ? (
            <DeviceActivationSummary
              device={completedSetup.device}
              source={completedSetup.dataSource}
              run={completedSetup.simulationRun}
            />
          ) : (
            <form
              data-draft-id="create-device-form"
              id="create-device-form"
              className="device-wizard form-stack"
              onSubmit={onSubmit}
            >
              {restoreFailed ? (
                <button type="button" className="ghost-button" onClick={recovery.retry}>
                  {t("devices.retrySetupRecoveryReads")}
                </button>
              ) : null}
              {restoringSetup ? (
                <p role="status">{t("devices.restoringAuthorizedSetupReferences")}</p>
              ) : null}
              {setupProgress.current.unknownStage ? (
                <DeviceSetupReconciliation
                  progress={setupProgress.current}
                  externalId={sourceId}
                  onReviewed={() => {
                    saveSetupCheckpoint();
                    setSetupError(null);
                    setWizardStep(3);
                    setSetupRevision((revision) => revision + 1);
                  }}
                  onDevice={(device) => {
                    setName(device.name);
                    setType(device.type);
                    setSelectedLocationId(device.locationId ?? "");
                  }}
                  onLocation={(id) => {
                    createdLocation.current = id;
                    setSelectedLocationId(id);
                    setLocationMode("existing");
                  }}
                />
              ) : null}
              {recovery.error ? (
                <div className="error-message" role="alert">
                  {recovery.error}
                </div>
              ) : null}
              {setupError ? (
                <div className="error-message" role="alert">
                  {setupError}
                </div>
              ) : null}
              {setupProgress.current.device ? (
                <div className="status-note">
                  {t("devices.device")} {setupProgress.current.device.name}{" "}
                  {t("devices.hasBeenCreatedRetryContinuesItsSetup")}{" "}
                  <Link to={`/devices/${setupProgress.current.device.id}`}>
                    {t("devices.openCreatedDevice")}
                  </Link>
                  <details>
                    <summary>{t("devices.completedSteps")}</summary>
                    <p>
                      <Trans
                        i18nKey="devices.device3"
                        values={{ value0: setupProgress.current.device.id }}
                      />
                    </p>
                    {setupProgress.current.dataSource ? (
                      <p>
                        <Trans
                          i18nKey="devices.source3"
                          values={{ value0: setupProgress.current.dataSource.id }}
                        />
                      </p>
                    ) : null}
                    {setupProgress.current.simulationConfig ? (
                      <p>{t("devices.simulatorConfigurationSaved")}</p>
                    ) : null}
                  </details>
                </div>
              ) : null}
              <div className="wizard-steps" aria-label={t("devices.addDeviceSteps")}>
                {wizardSteps.map((step, index) => (
                  <button
                    className={
                      index === wizardStep
                        ? "wizard-step wizard-step-active"
                        : index < wizardStep
                          ? "wizard-step wizard-step-done"
                          : "wizard-step"
                    }
                    type="button"
                    key={step}
                    onClick={() => setWizardStep(index)}
                    aria-current={index === wizardStep ? "step" : undefined}
                    disabled={
                      isSubmitting ||
                      Boolean(setupProgress.current.unknownStage) ||
                      (Boolean(setupProgress.current.device) && index < 2) ||
                      index > wizardStep
                    }
                  >
                    <span>{index + 1}</span>
                    {step}
                  </button>
                ))}
              </div>

              {wizardStep === 0 ? (
                <DeviceWizardBasics
                  name={name}
                  type={type}
                  manufacturer={manufacturer}
                  model={model}
                  deviceTypes={deviceTypes}
                  setName={setName}
                  setType={(value) => {
                    setType(value);
                    setDemoProfile(value === "VEHICLE" ? "VEHICLE_GPS" : "FRIDGE");
                    setDemoPreset(value === "VEHICLE" ? "CITY_LOOP" : "NORMAL_OPERATION");
                  }}
                  setManufacturer={setManufacturer}
                  setModel={setModel}
                />
              ) : null}

              {wizardStep === 1 ? (
                <div className="wizard-panel">
                  <label>
                    {t("devices.locationChoice")}{" "}
                    <select
                      value={locationMode}
                      onChange={(event) => setLocationMode(event.target.value)}
                    >
                      <option value="existing">{t("devices.useExistingLocation")}</option>
                      <option value="new">{t("devices.createNewLocation")}</option>
                    </select>
                  </label>
                  {locationMode === "existing" ? (
                    <>
                      <EntitySelector
                        loadOptions={locationOptions}
                        label={t("devices.existingLocation")}
                        options={locations.map((location) => ({
                          id: location.id,
                          name: locationLabel(location),
                        }))}
                        value={selectedLocationId}
                        onChange={setSelectedLocationId}
                      />
                    </>
                  ) : (
                    <>
                      <label>
                        {t("devices.newLocation")}{" "}
                        <input
                          value={newLocationName}
                          onChange={(event) => setNewLocationName(event.target.value)}
                          placeholder={t("devices.kitchen")}
                        />
                      </label>
                      {newLocationName.trim() ? (
                        <details>
                          <summary>{t("devices.additionalLocationDetails")}</summary>
                          <label>
                            {t("devices.parentLocation")}{" "}
                            <select
                              value={newLocationParentId}
                              onChange={(event) => setNewLocationParentId(event.target.value)}
                            >
                              <option value="">{t("devices.noParent")}</option>
                              {locations.map((location) => (
                                <option value={location.id} key={location.id}>
                                  {locationLabel(location)}
                                </option>
                              ))}
                            </select>
                          </label>
                          <div className="form-grid-two">
                            <label>
                              {t("devices.building")}{" "}
                              <input
                                value={newLocationBuilding}
                                onChange={(event) => setNewLocationBuilding(event.target.value)}
                                placeholder={t("devices.hq")}
                              />
                            </label>
                            <label>
                              {t("devices.floor")}{" "}
                              <input
                                value={newLocationFloor}
                                onChange={(event) => setNewLocationFloor(event.target.value)}
                                placeholder="2"
                              />
                            </label>
                            <label>
                              {t("devices.room")}{" "}
                              <input
                                value={newLocationRoom}
                                onChange={(event) => setNewLocationRoom(event.target.value)}
                                placeholder="204"
                              />
                            </label>
                            <label>
                              {t("devices.zone")}{" "}
                              <input
                                value={newLocationZone}
                                onChange={(event) => setNewLocationZone(event.target.value)}
                                placeholder={t("devices.north")}
                              />
                            </label>
                          </div>
                          <label>
                            {t("devices.tags")}{" "}
                            <input
                              value={newLocationTags}
                              onChange={(event) => setNewLocationTags(event.target.value)}
                              placeholder={t("devices.criticalIt")}
                            />
                          </label>
                        </details>
                      ) : null}
                    </>
                  )}
                </div>
              ) : null}

              {wizardStep === 2 ? (
                <div className="wizard-panel">
                  <div className="source-choice-grid">
                    <button
                      className={
                        sourceMode === "API"
                          ? "source-choice source-choice-active"
                          : "source-choice"
                      }
                      type="button"
                      disabled={Boolean(setupProgress.current.dataSource)}
                      onClick={() => setSourceMode("API")}
                    >
                      <Trans
                        i18nKey="devices.smartPlugApiRestTelemetrySourceForMetersPlugs"
                        components={{ part0: <strong />, part1: <span /> }}
                      />
                    </button>
                    <button
                      className={
                        sourceMode === "MQTT"
                          ? "source-choice source-choice-active"
                          : "source-choice"
                      }
                      type="button"
                      disabled={Boolean(setupProgress.current.dataSource)}
                      onClick={() => setSourceMode("MQTT")}
                    >
                      <Trans
                        i18nKey="devices.mqttSensorMqttTelemetrySourceForGatewayAndSensor"
                        components={{ part0: <strong />, part1: <span /> }}
                      />
                    </button>
                    <button
                      className={
                        sourceMode === "SIMULATOR"
                          ? "source-choice source-choice-active"
                          : "source-choice"
                      }
                      type="button"
                      disabled={Boolean(setupProgress.current.dataSource)}
                      onClick={() => setSourceMode("SIMULATOR")}
                    >
                      <strong>
                        {t("devices.simulatorDemoSource")}{" "}
                        <SimulatorStatusIcon resource={presetResource} />
                      </strong>
                      <span>{t("devices.createsSimulatorTelemetryWithoutEditingYamlFirst")}</span>
                    </button>
                  </div>

                  {sourceMode === "SIMULATOR" ? (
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
                            {type === "VEHICLE" ? (
                              <option value="VEHICLE_GPS">{t("devices.vehicleGps")}</option>
                            ) : (
                              <>
                                <option value="FRIDGE">{t("devices.fridge")}</option>
                                <option value="GENERIC_APPLIANCE">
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
                        {type === "VEHICLE"
                          ? "GPS coordinates, speed and course · City loop · 5 seconds · 30 minutes · 36 km/h. Adjust the saved configuration in Demo Tools."
                          : t(
                              "devices.expectedMetricsIncludeActivePowerVoltageCurrentAndAccumulatedEnergy",
                            )}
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
              ) : null}

              {wizardStep === 3 ? (
                <div className="wizard-panel wizard-review">
                  <dl>
                    <div>
                      <dt>{t("devices.device")}</dt>
                      <dd>
                        {name || t("devices.unnamedDevice")} -{" "}
                        {typeByCode.get(type) ?? formatEnum(type)}
                      </dd>
                    </div>
                    <div>
                      <dt>{t("devices.location")}</dt>
                      <dd>
                        {locationMode === "new"
                          ? newLocationName.trim()
                          : locationById.get(selectedLocationId) || t("devices.noLocationSelected")}
                      </dd>
                    </div>
                    <div>
                      <dt>{t("devices.telemetry")}</dt>
                      <dd>
                        {sourceMode === "SIMULATOR"
                          ? t("devices.valueDemoSource", { value0: selectedPreset.label })
                          : sourceMode === "MQTT"
                            ? "MQTT sensor"
                            : t("devices.smartPlugApi")}
                      </dd>
                    </div>
                    <div>
                      <dt>{t("devices.sourceId")}</dt>
                      <dd>{sourceIdPreview}</dd>
                    </div>
                  </dl>
                </div>
              ) : null}
            </form>
          )}
        </Dialog>
      ) : null}
    </>
  );
}
