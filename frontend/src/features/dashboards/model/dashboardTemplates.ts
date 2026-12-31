import { DashboardTimeMode, DashboardTimePreset } from "../../../dashboards/dashboardTimeContract";
import { BuiltInDeviceType } from "../../../devices/deviceContract";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import { t } from "../../../i18n";
import { apiRequest } from "../../../api/client";
import {
  commandKey,
  type DashboardDefinition,
  type DashboardWidget,
} from "../../../dashboards/dashboardsApi";
import { blankDashboard, normalizeLayouts } from "./dashboardLayout";
export interface TemplatePanel {
  key: string;
  type: string;
  title: string;
  slot: string | null;
  metric: string | null;
  unit: string | null;
  query: Record<string, unknown>;
  drillDown: string;
}
export interface DashboardTemplate {
  id: string;
  version: number;
  title: string;
  task: string;
  persona: string;
  segments: string[];
  available: boolean;
  explanation: string;
  period: string;
  seriesHours: number;
  slots: string[];
  panels: TemplatePanel[];
}
export const listDashboardTemplates = (signal?: AbortSignal) =>
  apiRequest<DashboardTemplate[]>("/dashboard-templates", { signal });
export interface TemplateBinding {
  deviceIds: string[];
  deviceNames?: Record<string, string>;
  locationId: string;
  missingKeys: string[];
  keepMissing: boolean;
  demo: boolean;
  independentMetersConfirmed?: boolean;
}
/** Materialize a safe independent snapshot. Imported resource IDs must be rebound. */
export function instantiateTemplate(
  template: DashboardTemplate,
  name: string,
  binding: TemplateBinding,
): DashboardDefinition {
  if (template.version !== 1 || !template.available)
    throw new Error(t("features.thisTemplateVersionOrCapabilityIsUnavailableChooseASupported"));
  if (!binding.deviceIds.length && !binding.locationId)
    throw new Error(t("features.chooseAuthorizedEquipmentOrALocation"));
  if (template.id === "energy" && !binding.independentMetersConfirmed)
    throw new Error(t("features.reviewTheIndependentPhysicalMeterBoundaryBeforeCreatingAnEnergy"));
  const base = blankDashboard(name);
  const scope = binding.deviceIds.length
    ? {
        mode: DashboardScopeMode.FIXED,
        deviceIds: binding.deviceIds,
        ...(template.id === "refrigeration" ? { deviceTypes: [BuiltInDeviceType.FRIDGE] } : {}),
      }
    : {
        mode: DashboardScopeMode.DYNAMIC,
        locationIds: [binding.locationId],
        includeSubtree: false,
        ...(template.id === "refrigeration" ? { deviceTypes: [BuiltInDeviceType.FRIDGE] } : {}),
      };
  const time = {
    mode: DashboardTimeMode.RELATIVE,
    preset: template.period as DashboardTimePreset,
    timezone: "UTC",
  };
  const widgets: DashboardWidget[] = [];
  for (const panel of template.panels) {
    const ids =
      panel.metric && template.id === "my-devices" && panel.type === "latest-value"
        ? binding.deviceIds
        : [binding.deviceIds[0]];
    for (const deviceId of ids.length ? ids : [undefined]) {
      const missing =
        binding.missingKeys.includes(panel.key) ||
        binding.missingKeys.includes(`${panel.key}:${deviceId}`);
      if (missing && !binding.keepMissing) continue;
      const query = {
        ...panel.query,
        ...(["energy-period", "peak-and-ranking", "estimated-cost", "uptime-or-cycle"].includes(
          panel.type,
        )
          ? { independentMetersConfirmed: binding.independentMetersConfirmed === true }
          : {}),
        ...(panel.metric ? { metric: panel.metric, unit: panel.unit } : {}),
        ...(panel.type === "time-series"
          ? {
              series: deviceId ? [{ deviceId, metric: panel.metric }] : [],
              time: {
                mode: DashboardTimeMode.RELATIVE,
                preset:
                  template.seriesHours === 6
                    ? DashboardTimePreset.LAST_6_HOURS
                    : DashboardTimePreset.LAST_24_HOURS,
                timezone: "UTC",
              },
            }
          : {}),
      };
      const equipment =
        deviceId && template.id === "my-devices" && panel.type === "latest-value"
          ? ` · ${binding.deviceNames?.[deviceId] ?? t("features.equipmentValue", { value0: binding.deviceIds.indexOf(deviceId) + 1 })}`
          : "";
      widgets.push({
        id: commandKey(),
        type: panel.type,
        typeVersion: 1,
        title:
          `${binding.demo ? "DEMO · " : ""}${panel.title}${equipment}${missing ? " · Measurement unavailable" : ""}`.slice(
            0,
            120,
          ),
        binding:
          missing || (panel.metric && !deviceId)
            ? { mode: DashboardScopeMode.UNBOUND }
            : panel.slot === "primary"
              ? { mode: DashboardScopeMode.FIXED, deviceIds: deviceId ? [deviceId] : [] }
              : scope,
        query,
        presentation: {
          format: "auto",
          ...(panel.type === "risk-list" ? { riskFilter: "HIGH_OR_UNKNOWN" } : {}),
        },
        navigation: { href: panel.drillDown },
        payload:
          panel.type === "context-note"
            ? {
                text: t(
                  "features.reviewRecordedEvidenceAndPlanMaintenanceAssignmentAndConfirmedCycle",
                ),
              }
            : {},
      });
    }
  }
  widgets.push({
    id: commandKey(),
    type: "context-note",
    typeVersion: 1,
    title: binding.demo ? "DEMO · Template context" : t("features.templateContext"),
    binding: { mode: DashboardScopeMode.ALL },
    query: {},
    presentation: {},
    navigation: {},
    payload: {
      text: t("features.createdFromValueVersionValueValuePersonaValueDoes", {
        value0: template.title,
        value1: template.version,
        value2: binding.demo ? t("features.demoEquipmentValuesAreRecordedDemoEvidence") : "",
        value3: template.persona,
      }),
      templateId: template.id,
      templateVersion: template.version,
    },
  });
  return normalizeLayouts({
    ...base,
    description: template.task,
    defaultContext: { scope, time },
    widgets,
  });
}
