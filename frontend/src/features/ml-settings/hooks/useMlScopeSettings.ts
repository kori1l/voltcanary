import { useSectionResource } from "../../../components/useSectionResource";
import { PredictionMode } from "../../../analytics/mlSettingsApi";
import { MaintenanceMlBehavior } from "../../../analytics/mlSettingsApi";
import { useTranslation } from "react-i18next";
import { FormEvent, useEffect, useRef, useState, useEffectEvent } from "react";
import { getLatestPrediction, PredictionResponse } from "../../../analytics/analyticsApi";
import {
  clearDeviceMlSettings,
  getAccountMlSettings,
  getDeviceMlSettings,
  MlSettingsResponse,
  MlSettingsValues,
  safeMlError,
  saveAccountMlSettings,
  saveDeviceMlSettings,
} from "../../../analytics/mlSettingsApi";
import {
  Device,
  DeviceType,
  getDevice,
  listDevices,
  listDeviceTypes,
} from "../../../devices/devicesApi";

const initial: MlSettingsValues = {
  mlEnabled: true,
  predictionMode: PredictionMode.MODEL_OR_BASELINE_HEURISTIC,
  confidenceWarningThreshold: 0.6,
  maintenanceBehavior: MaintenanceMlBehavior.REDUCE_CONFIDENCE,
  explanationsVisible: true,
};

const SELECTOR_DEVICE_LIMIT = 100;

export function useMlScopeSettings() {
  const { t } = useTranslation();
  const scopeGeneration = useRef(0);
  useEffect(
    () => () => {
      scopeGeneration.current++;
    },
    [],
  );
  const [values, setValues] = useState(initial);
  const [effective, setEffective] = useState<MlSettingsResponse | null>(null);
  const [deviceId, setDeviceId] = useState("");
  const [deviceMode, setDeviceMode] = useState(false);
  const [prediction, setPrediction] = useState<PredictionResponse | null>(null);
  const [statusError, setStatusError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const deviceSection = useSectionResource<Device[]>("ml-devices");
  const deviceTypeSection = useSectionResource<DeviceType[]>("ml-device-types");
  const [openedDevice, setOpenedDevice] = useState<Device | null>(null);
  const listedDevices = deviceSection.data ?? [];
  const devices =
    openedDevice && !listedDevices.some((device) => device.id === openedDevice.id)
      ? [...listedDevices, openedDevice]
      : listedDevices;
  const deviceTypes = deviceTypeSection.data ?? [];
  const loadInitial = useEffectEvent(() => {
    void loadAccount();
    void loadDevices();
    void loadDeviceTypes();
  });
  useEffect(() => loadInitial(), []);
  function adopt(v: MlSettingsResponse) {
    setEffective(v);
    setValues({
      mlEnabled: v.mlEnabled,
      predictionMode: v.predictionMode,
      confidenceWarningThreshold: v.confidenceWarningThreshold,
      maintenanceBehavior: v.maintenanceBehavior,
      explanationsVisible: v.explanationsVisible,
    });
  }

  async function loadAccount() {
    const generation = ++scopeGeneration.current;
    setEffective(null);
    setDeviceMode(false);
    setPrediction(null);
    setStatusError(null);
    setBusy(true);
    setError(null);
    try {
      const response = await getAccountMlSettings();
      if (generation !== scopeGeneration.current) return;
      adopt(response);
      setDeviceMode(false);
    } catch (e) {
      if (generation !== scopeGeneration.current) return;
      setError(safeMlError(e));
    } finally {
      if (generation === scopeGeneration.current) setBusy(false);
    }
  }

  async function loadDevice(selectedDeviceId = deviceId) {
    const generation = ++scopeGeneration.current;
    const requestedDeviceId = selectedDeviceId.trim();
    setPrediction(null);
    if (!requestedDeviceId) {
      setError(t("pages.deviceIdIsRequired"));
      return;
    }
    setEffective(null);
    setDeviceMode(true);
    setBusy(true);
    setError(null);
    setStatusError(null);
    try {
      const response = await getDeviceMlSettings(requestedDeviceId);
      if (generation !== scopeGeneration.current) return;
      adopt(response);
      setDeviceMode(true);
      if (!devices.some((device) => device.id === requestedDeviceId))
        void getDevice(requestedDeviceId)
          .then((device) => {
            if (generation === scopeGeneration.current && device.id === requestedDeviceId)
              setOpenedDevice(device);
          })
          .catch(() => {
            /* Ownership/settings evidence remains separate from unavailable device names/type. */
          });
      getLatestPrediction(requestedDeviceId)
        .then((response) => {
          if (generation === scopeGeneration.current) setPrediction(response);
        })
        .catch((e) => {
          if (generation !== scopeGeneration.current) return;
          setPrediction(null);
          setStatusError(safeMlError(e));
        });
    } catch (e) {
      if (generation !== scopeGeneration.current) return;
      setError(safeMlError(e));
    } finally {
      if (generation === scopeGeneration.current) setBusy(false);
    }
  }

  const loadDevices = () => deviceSection.load(() => listDevices({ limit: SELECTOR_DEVICE_LIMIT }));
  const loadDeviceTypes = () => deviceTypeSection.load(listDeviceTypes);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (busy || !effective || (deviceMode && effective.deviceId !== deviceId.trim())) {
      setError(t("features.loadTheSelectedScopeBeforeSavingItsSettings"));
      return;
    }
    if (values.confidenceWarningThreshold < 0 || values.confidenceWarningThreshold > 1) {
      setError(t("features.confidenceThresholdMustBeBetween0And1"));
      return;
    }
    if (!values.mlEnabled && values.predictionMode !== PredictionMode.RULE_BASED_ONLY) {
      setError(t("features.disabledMlRequiresRuleBasedOnlyMode"));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      adopt(
        deviceMode
          ? await saveDeviceMlSettings(deviceId, values)
          : await saveAccountMlSettings(values),
      );
      setMessage("ML settings saved");
    } catch (x) {
      setError(safeMlError(x));
    } finally {
      setBusy(false);
    }
  }

  async function clearOverride() {
    if (busy || !effective || effective.deviceId !== deviceId.trim()) return;
    setBusy(true);
    try {
      await clearDeviceMlSettings(deviceId);
      adopt(await getDeviceMlSettings(deviceId));
      setMessage(t("features.deviceNowInheritsAccountDefaults"));
    } catch (e) {
      setError(safeMlError(e));
    } finally {
      setBusy(false);
    }
  }

  const set = <K extends keyof MlSettingsValues>(key: K, value: MlSettingsValues[K]) =>
    setValues((v) => ({ ...v, [key]: value }));

  return {
    values,
    setValues,
    effective,
    deviceId,
    setDeviceId,
    deviceMode,
    prediction,
    statusError,
    error,
    setError,
    message,
    setMessage,
    busy,
    setBusy,
    devices,
    deviceTypes,
    selectorSections: [
      { label: t("features.deviceList"), resource: deviceSection, retry: loadDevices },
      { label: t("features.deviceTypeList"), resource: deviceTypeSection, retry: loadDeviceTypes },
    ],
    loadAccount,
    loadDevice,
    save,
    clearOverride,
    set,
  };
}
