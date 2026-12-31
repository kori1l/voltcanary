import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import {
  commandKey,
  type DashboardWidget,
  type RuntimeContext,
} from "../../../dashboards/dashboardsApi";
import { visualizationLabels, type Visualization } from "./dashboardVisualization";

export const MAX_DASHBOARD_WIDGETS = 24;
const DEFAULT_ROW_LIMIT = 20;

/** Widget types that show nothing until the user selects their equipment. */
const equipmentWidgetTypes = [
  "latest-value",
  "time-series",
  "metric-summary",
  "vehicle-map",
  "vehicle-value",
  "vehicle-timeline",
];
/** Widget types that read private records and so are not offered on team dashboards. */
const privateWidgetTypes = ["configured-records", "rule-window-result"];

export function availableWidgetTypes(manifests: WidgetManifest[], context: RuntimeContext) {
  return context.scope?.workspaceId
    ? manifests.filter((manifest) => !privateWidgetTypes.includes(manifest.type))
    : manifests;
}

export function newWidget(
  manifest: WidgetManifest,
  context: RuntimeContext,
  visualization?: Visualization,
): DashboardWidget {
  const { workspaceId, accountId } = context.scope ?? {};
  return {
    id: commandKey(),
    type: manifest.type,
    typeVersion: manifest.typeVersion,
    title: visualization
      ? `${visualizationLabels[visualization]} · ${manifest.title}`
      : manifest.title,
    binding: {
      ...(workspaceId ? { workspaceId, accountId } : {}),
      mode: equipmentWidgetTypes.includes(manifest.type)
        ? DashboardScopeMode.UNBOUND
        : DashboardScopeMode.DYNAMIC,
    },
    query: { rows: DEFAULT_ROW_LIMIT },
    presentation: visualization ? { visualization } : {},
    navigation: {},
    payload: {},
  };
}
