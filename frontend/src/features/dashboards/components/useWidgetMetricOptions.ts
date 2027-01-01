import { WidgetType } from "../../../dashboards/dashboardQueriesApi";
import { t as translate } from "../../../i18n";
import { useEffect, useState } from "react";
import { variableDescriptors, type VariableDescriptor } from "../../device-variables/variablesApi";
import { getTelemetryMetrics, type TelemetryMetricMetadata } from "../../../telemetry/telemetryApi";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { workspaceTelemetryMetrics } from "../model/dashboardBusinessApi";

/** Loads only owner-visible choices, discarding results after the binding changes. */
export function useWidgetMetricOptions(
  widgetType: string,
  binding: DashboardWidget["binding"],
  needsMetric: boolean,
) {
  const deviceId = binding.deviceIds?.[0] ?? "";
  const [metrics, setMetrics] = useState<TelemetryMetricMetadata[]>([]);
  const [metricError, setMetricError] = useState<string | null>(null);
  const [variableOptions, setVariableOptions] = useState<VariableDescriptor[]>([]);
  const [variableError, setVariableError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    setVariableOptions([]);
    setVariableError("");
    if (deviceId && widgetType === WidgetType.TIME_SERIES && !binding.workspaceId)
      void variableDescriptors(deviceId, controller.signal)
        .then((items) => {
          if (!controller.signal.aborted) setVariableOptions(items);
        })
        .catch(() => {
          if (!controller.signal.aborted)
            setVariableError(translate("features.storedVariableChoicesAreUnavailable"));
        });
    return () => controller.abort();
  }, [deviceId, widgetType, binding.workspaceId]);
  useEffect(() => {
    setMetrics([]);
    setMetricError(null);
    if (!deviceId || !needsMetric) return;
    const controller = new AbortController();
    const asOf = Date.now();
    void (
      binding.workspaceId && binding.accountId
        ? workspaceTelemetryMetrics(
            binding.workspaceId,
            binding.accountId,
            deviceId,
            new Date(asOf - 30 * 86400000).toISOString(),
            new Date(asOf).toISOString(),
            controller.signal,
          )
        : getTelemetryMetrics(
            deviceId,
            new Date(asOf - 30 * 86400000).toISOString(),
            new Date(asOf).toISOString(),
            controller.signal,
          )
    )
      .then((items) => {
        if (!controller.signal.aborted) setMetrics(items);
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setMetricError(
            error instanceof Error ? error.message : translate("features.metricsUnavailable"),
          );
      });
    return () => controller.abort();
  }, [deviceId, needsMetric, binding.workspaceId, binding.accountId]);
  return { metrics, metricError, variableOptions, variableError };
}
