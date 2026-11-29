import { DeviceAnalyticsChart } from "./DeviceAnalyticsChart";
import { DeviceAnalyticsSummary } from "./DeviceAnalyticsSummary";
import { DeviceAnalyticsEvidence } from "./DeviceAnalyticsEvidence";
import { useDeviceInsights } from "./useDeviceInsights";
import { useDeviceAnalyticsWorkspace } from "./useDeviceAnalyticsWorkspace";
import { useDeviceTelemetryWorkspace } from "./useDeviceTelemetryWorkspace";
import { useDeviceMaintenanceActions } from "./useDeviceMaintenanceActions";

export function DeviceAnalyticsPanel({
  telemetry,
  insights,
  analytics,
  maintenanceWindows,
  isChecked,
  onCheck,
}: {
  telemetry: ReturnType<typeof useDeviceTelemetryWorkspace>;
  insights: ReturnType<typeof useDeviceInsights>;
  analytics: ReturnType<typeof useDeviceAnalyticsWorkspace>;
  maintenanceWindows: ReturnType<typeof useDeviceMaintenanceActions>["maintenanceWindows"];
  isChecked: boolean;
  onCheck: () => void;
}) {
  function selectMetric(key: string) {
    telemetry.setExpandedChartMetricKey(key || null);
    if (key)
      telemetry.setSelectedChartMetricKeys((current) =>
        current.includes(key) ? current : [...current, key],
      );
  }
  return (
    <section className="analytics-workbench">
      <DeviceAnalyticsSummary insights={insights} risk={analytics.risk} />
      <DeviceAnalyticsChart
        telemetry={telemetry}
        insights={insights}
        analyticsJob={analytics.analyticsJob}
        maintenanceWindows={maintenanceWindows}
        onSelectMetric={selectMetric}
      />
      <DeviceAnalyticsEvidence
        insights={insights}
        isChecked={isChecked}
        onCheck={onCheck}
        onSelectMetric={selectMetric}
      />
    </section>
  );
}
