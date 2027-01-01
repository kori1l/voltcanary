import { t } from "../i18n";
import { DefaultSimulationPreset } from "../simulation/simulationContract";

/** Offered while the preset list of the simulator is not available. */
export const offlineSimulationPresets = [
  {
    value: DefaultSimulationPreset.NORMAL_OPERATION,
    get label() {
      return t("devices.normalOperation");
    },
    get detail() {
      return t("devices.stableTelemetryForTestingDashboardsAndCharts");
    },
  },
  {
    value: "POWER_SPIKE",
    get label() {
      return t("devices.powerSpike");
    },
    get detail() {
      return t("devices.shortHighPowerEventThatShouldExerciseAlertRules");
    },
  },
  {
    value: "OFFLINE_WINDOW",
    get label() {
      return t("devices.offlineWindow");
    },
    get detail() {
      return t("devices.temporaryTelemetryGapForOfflineDetectionWorkflows");
    },
  },
  {
    value: "CONSUMPTION_GROWTH",
    get label() {
      return t("devices.consumptionGrowth");
    },
    get detail() {
      return t("devices.gradualLoadIncreaseForTrendAndBaselineRules");
    },
  },
] as const;
