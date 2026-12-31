import { t } from "../../../i18n";
import { MetricDefinition, MetricThreshold } from "./telemetry.types";

export const DEFAULT_METRIC_DEFINITIONS: MetricDefinition[] = [
  {
    id: "activePowerW",
    key: "activePowerW",
    get name() {
      return t("devices.activePower");
    },
    unit: "W",
    kind: "gauge",
    get description() {
      return t("features.currentDevicePowerDraw");
    },
    defaultVisible: true,
    order: 10,
  },
  {
    id: "voltageV",
    key: "voltageV",
    get name() {
      return t("devices.voltage");
    },
    unit: "V",
    kind: "gauge",
    get description() {
      return t("features.inputVoltageReportedByTheDevice");
    },
    defaultVisible: true,
    order: 20,
  },
  {
    id: "currentA",
    key: "currentA",
    get name() {
      return t("devices.current");
    },
    unit: "A",
    kind: "gauge",
    get description() {
      return t("features.currentDerivedFromPowerAndVoltage");
    },
    defaultVisible: true,
    order: 30,
  },
  {
    id: "energyWh",
    key: "energyWh",
    get name() {
      return t("devices.energy");
    },
    unit: "Wh",
    kind: "accumulator",
    get description() {
      return t("features.accumulatedEnergyConsumption");
    },
    defaultVisible: true,
    order: 40,
  },
  {
    id: "rssi",
    key: "rssi",
    get name() {
      return t("devices.signalStrength");
    },
    unit: "dBm",
    kind: "signal",
    get description() {
      return t("features.telemetryRadioOrNetworkSignalStrength");
    },
    defaultVisible: false,
    order: 50,
  },
  {
    id: "temperatureC",
    key: "temperatureC",
    get name() {
      return t("aiAgent.temperature");
    },
    unit: "C",
    kind: "gauge",
    get description() {
      return t("features.deviceOrAssetTemperature");
    },
    defaultVisible: false,
    order: 60,
  },
  {
    id: "vibrationMmS",
    key: "vibrationMmS",
    get name() {
      return t("features.vibration");
    },
    unit: "mm/s",
    kind: "gauge",
    get description() {
      return t("features.vibrationVelocityReportedByRotatingOrMovingAssets");
    },
    defaultVisible: false,
    order: 70,
  },
  {
    id: "runtimeHours",
    key: "runtimeHours",
    get name() {
      return t("features.runtime");
    },
    unit: "h",
    kind: "accumulator",
    get description() {
      return t("features.accumulatedPoweredOrActiveRuntime");
    },
    defaultVisible: false,
    order: 80,
  },
  {
    id: "powerFactor",
    key: "powerFactor",
    get name() {
      return t("features.powerFactor");
    },
    unit: "ratio",
    kind: "gauge",
    get description() {
      return t("features.ratioOfRealPowerToApparentPower");
    },
    defaultVisible: false,
    order: 90,
  },
  {
    id: "frequencyHz",
    key: "frequencyHz",
    get name() {
      return t("features.frequency");
    },
    unit: "Hz",
    kind: "gauge",
    get description() {
      return t("features.inputElectricalFrequency");
    },
    defaultVisible: false,
    order: 100,
  },
];

export const DEFAULT_THRESHOLDS: MetricThreshold[] = [
  {
    metricKey: "activePowerW",
    normalMin: 0,
    warningMax: 180,
    criticalMax: 400,
    spikeThreshold: 180,
    spikeDurationSec: 20,
  },
  {
    metricKey: "voltageV",
    normalMin: 228,
    normalMax: 232,
    warningMin: 225,
    warningMax: 235,
    criticalMin: 220,
    criticalMax: 240,
  },
  {
    metricKey: "currentA",
    normalMin: 0,
    warningMax: 1,
    criticalMax: 2,
  },
  {
    metricKey: "rssi",
    normalMin: -70,
    warningMin: -80,
    criticalMin: -90,
  },
  {
    metricKey: "temperatureC",
    warningMax: 70,
    criticalMax: 90,
  },
  {
    metricKey: "vibrationMmS",
    warningMax: 7,
    criticalMax: 12,
  },
  {
    metricKey: "powerFactor",
    normalMin: 0.85,
    warningMin: 0.7,
    criticalMin: 0.5,
  },
  {
    metricKey: "frequencyHz",
    normalMin: 49,
    normalMax: 61,
    warningMin: 47,
    warningMax: 63,
    criticalMin: 45,
    criticalMax: 65,
  },
];

export const STALE_AFTER_MS = 10 * 60 * 1000;
