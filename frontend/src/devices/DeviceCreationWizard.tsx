import { LocationChoice } from "./deviceContract";
import { CreatedDeviceNote } from "./CreatedDeviceNote";
import { DeviceWizardLocation } from "./DeviceWizardLocation";
import { DeviceWizardReview } from "./DeviceWizardReview";
import { DeviceWizardSource } from "./DeviceWizardSource";
import { SimulationProfile, defaultSimulationPreset } from "../simulation/simulationContract";
import { BuiltInDeviceType } from "./deviceContract";
import { useTranslation } from "react-i18next";
import { DeviceWizardBasics } from "./DeviceWizardBasics";
import { Dialog, DialogClose } from "../components/Dialog";
import { DeviceActivationSummary, activationRoute } from "./DeviceActivationSummary";
import { DeviceSetupReconciliation } from "./DeviceSetupReconciliation";

import { useDeviceCreation, type DeviceCreationProps } from "./useDeviceCreation";

export function DeviceCreationWizard(props: DeviceCreationProps) {
  const { t } = useTranslation();
  const creation = useDeviceCreation(props);
  const {
    confirmation,
    navigate,
    isSubmitting,
    completedSetup,
    setSelectedLocationId,
    name,
    setName,
    type,
    setType,
    manufacturer,
    setManufacturer,
    model,
    setModel,
    sourceId,
    setDemoProfile,
    setDemoPreset,
    wizardStep,
    setWizardStep,
    setupProgress,
    setSetupRevision,
    createdLocation,
    setupError,
    setSetupError,
    setLocationMode,
    isCreateOpen,
    setIsCreateOpen,
    canAdvanceWizard,
    saveSetupCheckpoint,
    recovery,
    restoringSetup,
    restoreFailed,
    openCreateWizard,
    resetCreateForm,
    onSubmit,
    wizardSteps,
  } = creation;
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
                    setLocationMode(LocationChoice.EXISTING);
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
                <CreatedDeviceNote
                  progress={setupProgress.current}
                  device={setupProgress.current.device}
                />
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
                    setDemoProfile(
                      value === BuiltInDeviceType.VEHICLE
                        ? SimulationProfile.VEHICLE_GPS
                        : SimulationProfile.FRIDGE,
                    );
                    setDemoPreset(
                      defaultSimulationPreset(
                        value === BuiltInDeviceType.VEHICLE
                          ? SimulationProfile.VEHICLE_GPS
                          : SimulationProfile.FRIDGE,
                      ),
                    );
                  }}
                  setManufacturer={setManufacturer}
                  setModel={setModel}
                />
              ) : null}

              {wizardStep === 1 ? (
                <DeviceWizardLocation
                  creation={creation}
                  locations={locations}
                  loadLocations={locationOptions}
                />
              ) : null}

              {wizardStep === 2 ? <DeviceWizardSource creation={creation} /> : null}

              {wizardStep === 3 ? <DeviceWizardReview creation={creation} /> : null}
            </form>
          )}
        </Dialog>
      ) : null}
    </>
  );
}
