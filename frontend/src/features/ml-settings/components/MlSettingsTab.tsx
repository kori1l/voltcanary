import { codeLabel } from "../../../shared/codeLabel";
import {
  PredictionMode,
  MlSettingsSource,
  MlSettingsResponse,
  MlSettingsValues,
} from "../../../analytics/mlSettingsApi";
import { useTranslation } from "react-i18next";
import { FormEvent } from "react";
import { PredictionResponse } from "../../../analytics/analyticsApi";
import { Device } from "../../../devices/devicesApi";
import { loadDeviceOptions } from "../../../devices/fleetEntityOptions";
import { EntitySelector } from "../../../components/EntitySelector";
import { useActionConfirmation } from "../../../components/useActionConfirmation";
import { deviceLabel } from "../model/mlConsolePresentation";
import { MlStatus } from "./MlPredictionStatus";

export function SettingsTab(props: {
  busy: boolean;
  clearOverride: () => Promise<void>;
  deviceId: string;
  deviceMode: boolean;
  devices: Device[];
  effective: MlSettingsResponse | null;
  loadAccount: () => Promise<void>;
  loadDevice: () => Promise<void>;
  prediction: PredictionResponse | null;
  save: (e: FormEvent) => Promise<void>;
  setDeviceId: (value: string) => void;
  setValue: <K extends keyof MlSettingsValues>(key: K, value: MlSettingsValues[K]) => void;
  statusError: string | null;
  values: MlSettingsValues;
}) {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const scopeReady = Boolean(
    props.effective && (!props.deviceMode || props.effective.deviceId === props.deviceId.trim()),
  );
  return (
    <>
      {confirmation.dialog}
      <section className="panel ml-scope">
        <div className="section-header">
          <div>
            <h2>{t("features.scope")}</h2>
            <p>{t("features.accountDefaultsOrAPerDeviceOverride")}</p>
          </div>
          <span className="status-badge">
            {props.effective
              ? codeLabel(props.effective.source)
              : props.busy
                ? t("features.loading2")
                : t("features.unavailable4")}
          </span>
        </div>
        <div className="action-row action-row-start">
          <button className="ghost-button" onClick={() => void props.loadAccount()} type="button">
            {t("features.accountDefaults")}
          </button>
          <EntitySelector
            loadOptions={loadDeviceOptions}
            label={t("features.predictionDevice")}
            options={props.devices.map((device) => ({
              id: device.id,
              name: deviceLabel(device),
              status: device.status,
            }))}
            value={props.deviceId}
            onChange={props.setDeviceId}
          />
          <details>
            <summary>{t("features.advancedDeviceIdentifier")}</summary>
            <label>
              {t("features.deviceId")}{" "}
              <input value={props.deviceId} onChange={(e) => props.setDeviceId(e.target.value)} />
            </label>
          </details>
          <button className="ghost-button" onClick={() => void props.loadDevice()} type="button">
            {t("features.loadDevice")}
          </button>
        </div>
      </section>
      <div className="settings-grid">
        <form className="panel ml-settings-form" onSubmit={props.save}>
          <div className="section-header">
            <div>
              <h2>{t("features.predictionPreferences")}</h2>
              <p>{t("features.savedServerSideAndAppliedToAnalyticsRecalculation")}</p>
            </div>
          </div>
          <label>
            <input
              checked={props.values.mlEnabled}
              onChange={(e) => {
                props.setValue("mlEnabled", e.target.checked);
                if (!e.target.checked)
                  props.setValue("predictionMode", PredictionMode.RULE_BASED_ONLY);
              }}
              type="checkbox"
            />{" "}
            {t("features.enableMlAssistedPredictions")}
          </label>
          <label>
            {t("features.allowedPredictionMode")}{" "}
            <select
              value={props.values.predictionMode}
              onChange={(e) =>
                props.setValue(
                  "predictionMode",
                  e.target.value as MlSettingsValues["predictionMode"],
                )
              }
            >
              <option value="MODEL_ONLY">{t("features.trainedModelOnly")}</option>
              <option value="MODEL_OR_BASELINE_HEURISTIC">
                {t("features.modelOrBaselineHeuristic")}
              </option>
              <option value="RULE_BASED_ONLY">{t("features.ruleBasedFallbackOnly")}</option>
            </select>
            <small>
              {t("features.controlsWhetherTrainedModelBaselineHeuristicOrOnlyDeterministicRules")}
            </small>
          </label>
          <label>
            {t("features.confidenceWarningThreshold")}{" "}
            <input
              max="1"
              min="0"
              onChange={(e) => props.setValue("confidenceWarningThreshold", Number(e.target.value))}
              step="0.01"
              type="number"
              value={props.values.confidenceWarningThreshold}
            />
            <small>{t("features.aThresholdForWarningOnInferenceConfidenceItIsNot")}</small>
          </label>
          <label>
            {t("features.maintenanceExclusions")}{" "}
            <select
              value={props.values.maintenanceBehavior}
              onChange={(e) =>
                props.setValue(
                  "maintenanceBehavior",
                  e.target.value as MlSettingsValues["maintenanceBehavior"],
                )
              }
            >
              <option value="SUPPRESS_ML">{t("features.suppressMlCalls")}</option>
              <option value="REDUCE_CONFIDENCE">{t("features.reduceConfidence")}</option>
            </select>
            <small>
              {t(
                "features.controlsWhetherExcludedMaintenanceDataPreventsInferenceOrLowersConfidence",
              )}
            </small>
          </label>
          <label>
            <input
              checked={props.values.explanationsVisible}
              onChange={(e) => props.setValue("explanationsVisible", e.target.checked)}
              type="checkbox"
            />{" "}
            {t("features.showPredictionExplanations")}
          </label>
          <div className="action-row action-row-start">
            <button className="primary-button" disabled={props.busy || !scopeReady}>
              {t("features.saveSettings")}
            </button>
            {props.deviceMode && props.effective?.source === MlSettingsSource.DEVICE_OVERRIDE && (
              <button
                className="ghost-button"
                disabled={props.busy || !scopeReady}
                onClick={async () => {
                  if (
                    (await confirmation.confirm({
                      title: t("features.clearDeviceOverride"),
                      object:
                        props.devices.find((device) => device.id === props.deviceId)?.name ??
                        t("features.selectedDevice"),
                      impact: t("features.removeThisDeviceSPredictionPreferencesTheDeviceWill"),
                    })) !== null
                  )
                    await props.clearOverride();
                }}
                type="button"
              >
                {t("features.clearOverride")}
              </button>
            )}
          </div>
        </form>
        <MlStatus
          deviceMode={props.deviceMode}
          error={props.statusError}
          prediction={props.prediction}
        />
      </div>
    </>
  );
}
