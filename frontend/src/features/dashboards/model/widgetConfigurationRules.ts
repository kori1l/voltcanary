import {
  CapabilityValueType,
  WidgetDataKind,
} from "../../../dashboards/dashboardCapabilityContract";
import { WidgetEvidenceKind } from "../../../dashboards/dashboardEvidenceContract";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { configuredRecordsSelection } from "./configuredRecordsQuery";

export type WidgetSeries = { deviceId: string; metric: string };

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
export const isUuid = (value: unknown) => uuidPattern.test(String(value ?? ""));

/** The kinds of data that a widget type reads, taken from its manifest. */
export function widgetDataNeeds(manifest: WidgetManifest) {
  const configuredRecords = manifest.resultType === WidgetEvidenceKind.CONFIGURED_RECORDS;
  const ruleMeasure = manifest.resultType === WidgetEvidenceKind.RULE_WINDOW_RESULT;
  return {
    configuredRecords,
    ruleMeasure,
    position: manifest.capabilities?.binding.sourceRequired === true,
    metric: manifest.capabilities?.binding.metricRequired === true,
    binding:
      !configuredRecords &&
      !ruleMeasure &&
      manifest.capabilities?.dataKind !== WidgetDataKind.OPERATOR_TEXT,
  };
}

/** Whether the draft can be saved, so the dashboard service accepts it. */
export function isWidgetConfigurationValid(
  draft: DashboardWidget,
  manifest: WidgetManifest,
  { fieldCompatible, metricSelected }: { fieldCompatible: boolean; metricSelected: boolean },
) {
  const needs = widgetDataNeeds(manifest);
  const { capabilities } = manifest;
  const deviceIds = draft.binding.deviceIds ?? [];
  const mode = draft.binding.mode;
  if (!fieldCompatible) return false;
  if (needs.configuredRecords)
    if (draft.binding.workspaceId || !configuredRecordsSelection(draft.query).columns.length)
      return false;
  if (needs.ruleMeasure)
    if (draft.binding.workspaceId || !isUuid(draft.query.epoch) || !isUuid(draft.query.measure))
      return false;
  if (needs.binding) {
    if (!capabilities?.binding.modes.includes(mode ?? DashboardScopeMode.ALL)) return false;
    if (deviceIds.length > capabilities.binding.maxDevices) return false;
  }
  if (needs.position) {
    if (!deviceIds[0] || mode !== DashboardScopeMode.FIXED) return false;
    const showsField = !capabilities?.valueTypes.includes(CapabilityValueType.COORDINATES);
    if (showsField && (!draft.presentation.vehicleField || deviceIds.length !== 1)) return false;
    const fleetSources = draft.query.vehicleSources as Record<string, string> | undefined;
    if (fleetSources ? deviceIds.some((id) => !fleetSources[id]) : !draft.query.sourceId)
      return false;
  }
  if (needs.metric && (!metricSelected || !deviceIds[0])) return false;
  return (
    mode !== DashboardScopeMode.FIXED ||
    (deviceIds.every(Boolean) && new Set(deviceIds).size === deviceIds.length)
  );
}
