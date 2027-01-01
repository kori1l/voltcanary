import { getTelemetryMetrics } from "../../../telemetry/telemetryApi";
import { WidgetType } from "../../../dashboards/dashboardQueriesApi";
import { BuiltInDeviceType } from "../../../devices/deviceContract";
import { listDevices, type Device } from "../../../devices/devicesApi";
import { t } from "../../../i18n";
import { SpecialTemplate, type DashboardTemplate } from "./dashboardTemplates";

const DEVICE_PAGE_SIZE = 100;
const MAX_SCOPE_DEVICES = 500;
/** A metric counts as registered when it was recorded in this period. */
const METRIC_LOOKBACK_MS = 30 * 24 * 60 * 60 * 1000;

export interface ResolvedTemplateBinding {
  devices: Device[];
  /** Panel keys, or `panel:device` for a value panel per device, that have no matching metric. */
  missing: string[];
}

/** Checks the chosen equipment against current access and the metrics that the template needs. */
export async function resolveTemplateBinding(
  template: DashboardTemplate,
  chosenIds: readonly string[],
  locationId: string,
): Promise<ResolvedTemplateBinding> {
  const permitted = await devicesInScope(template, locationId);
  if (new Set(chosenIds).size !== chosenIds.length)
    throw new Error(t("features.chooseEachDeviceOnlyOnce"));
  if (chosenIds.some((id) => !permitted.some((device) => device.id === id)))
    throw new Error(t("features.aBindingIsNoLongerAuthorizedInThisScopeRebind"));
  const devices = chosenIds.length
    ? permitted.filter((device) => chosenIds.includes(device.id))
    : permitted;
  if (!devices.length) throw new Error(t("features.noAuthorizedEquipmentInThisScope"));
  return { devices, missing: await missingMetrics(template, chosenIds) };
}

async function devicesInScope(template: DashboardTemplate, locationId: string) {
  const permitted: Device[] = [];
  for (let offset = 0; ; offset += DEVICE_PAGE_SIZE) {
    if (offset >= MAX_SCOPE_DEVICES)
      throw new Error(t("features.scopeExceeds500DevicesSelectANarrowerLocation"));
    const page = await listDevices({
      locationId: locationId || undefined,
      type: template.id === SpecialTemplate.REFRIGERATION ? BuiltInDeviceType.FRIDGE : undefined,
      limit: DEVICE_PAGE_SIZE,
      offset,
    });
    permitted.push(...page);
    if (page.length < DEVICE_PAGE_SIZE) return permitted;
  }
}

async function missingMetrics(template: DashboardTemplate, chosenIds: readonly string[]) {
  const measured = template.panels.filter((panel) => panel.metric);
  const [primary] = chosenIds;
  if (!measured.length) return [];
  if (!primary) return measured.map((panel) => panel.key);
  const perDevice = template.id === SpecialTemplate.MY_DEVICES;
  const to = Date.now();
  const metricSets = await Promise.all(
    (perDevice ? chosenIds : [primary]).map((id) =>
      getTelemetryMetrics(
        id,
        new Date(to - METRIC_LOOKBACK_MS).toISOString(),
        new Date(to).toISOString(),
      ),
    ),
  );
  return measured.flatMap((panel) => {
    const registered = metricSets.map((metrics) =>
      metrics.some((metric) => metric.name === panel.metric && metric.unit === panel.unit),
    );
    if (perDevice && panel.type === WidgetType.LATEST_VALUE)
      return chosenIds.filter((_, index) => !registered[index]).map((id) => `${panel.key}:${id}`);
    return registered[0] ? [] : [panel.key];
  });
}
