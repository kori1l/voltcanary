import { isOneOf } from "../../../shared/valueMembership";
import { WidgetType } from "../../../dashboards/dashboardQueriesApi";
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
/** Newer template versions need a newer console. */
export const SUPPORTED_TEMPLATE_VERSION = 1;

/** Templates of the server catalog whose binding needs an extra step. */
export const SpecialTemplate = {
  ENERGY: "energy",
  REFRIGERATION: "refrigeration",
  MY_DEVICES: "my-devices",
} as const;
export type SpecialTemplate = (typeof SpecialTemplate)[keyof typeof SpecialTemplate];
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
  if (template.version !== SUPPORTED_TEMPLATE_VERSION || !template.available)
    throw new Error(t("features.thisTemplateVersionOrCapabilityIsUnavailableChooseASupported"));
  if (!binding.deviceIds.length && !binding.locationId)
    throw new Error(t("features.chooseAuthorizedEquipmentOrALocation"));
  if (template.id === SpecialTemplate.ENERGY && !binding.independentMetersConfirmed)
    throw new Error(t("features.reviewTheIndependentPhysicalMeterBoundaryBeforeCreatingAnEnergy"));
  const base = blankDashboard(name);
  const scope = binding.deviceIds.length
    ? {
        mode: DashboardScopeMode.FIXED,
        deviceIds: binding.deviceIds,
        ...(template.id === SpecialTemplate.REFRIGERATION
          ? { deviceTypes: [BuiltInDeviceType.FRIDGE] }
          : {}),
      }
    : {
        mode: DashboardScopeMode.DYNAMIC,
        locationIds: [binding.locationId],
        includeSubtree: false,
        ...(template.id === SpecialTemplate.REFRIGERATION
          ? { deviceTypes: [BuiltInDeviceType.FRIDGE] }
          : {}),
      };
  const time = {
    mode: DashboardTimeMode.RELATIVE,
    preset: template.period as DashboardTimePreset,
    timezone: "UTC",
  };
  const widgets: DashboardWidget[] = [];
  for (const panel of template.panels) {
    const ids =
      panel.metric &&
      template.id === SpecialTemplate.MY_DEVICES &&
      panel.type === WidgetType.LATEST_VALUE
        ? binding.deviceIds
        : [binding.deviceIds[0]];
    for (const deviceId of ids.length ? ids : [undefined]) {
      const missing =
        binding.missingKeys.includes(panel.key) ||
        binding.missingKeys.includes(`${panel.key}:${deviceId}`);
      if (missing && !binding.keepMissing) continue;
      const query = {
        ...panel.query,
        ...(isOneOf(panel.type, [
          WidgetType.ENERGY_PERIOD,
          WidgetType.PEAK_AND_RANKING,
          WidgetType.ESTIMATED_COST,
          WidgetType.UPTIME_OR_CYCLE,
        ])
          ? { independentMetersConfirmed: binding.independentMetersConfirmed === true }
          : {}),
        ...(panel.metric ? { metric: panel.metric, unit: panel.unit } : {}),
        ...(panel.type === WidgetType.TIME_SERIES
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
        deviceId &&
        template.id === SpecialTemplate.MY_DEVICES &&
        panel.type === WidgetType.LATEST_VALUE
          ? ` · ${binding.deviceNames?.[deviceId] ?? t("features.equipmentValue", { value0: binding.deviceIds.indexOf(deviceId) + 1 })}`
          : "";
      widgets.push({
        id: commandKey(),
        type: panel.type,
        typeVersion: 1,
        title:
          `${binding.demo ? "DEMO · " : ""}${panel.title}${equipment}${missing ? ` · ${t("features.measurementUnavailable")}` : ""}`.slice(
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
          ...(panel.type === WidgetType.RISK_LIST ? { riskFilter: "HIGH_OR_UNKNOWN" } : {}),
        },
        navigation: { href: panel.drillDown },
        payload:
          panel.type === WidgetType.CONTEXT_NOTE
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
    type: WidgetType.CONTEXT_NOTE,
    typeVersion: 1,
    title: binding.demo ? t("features.demoTemplateContext") : t("features.templateContext"),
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
