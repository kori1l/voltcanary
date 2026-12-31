import { isOneOf } from "../../../shared/valueMembership";
import { WidgetType, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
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
  WidgetType.LATEST_VALUE,
  WidgetType.TIME_SERIES,
  WidgetType.METRIC_SUMMARY,
  WidgetType.VEHICLE_MAP,
  WidgetType.VEHICLE_VALUE,
  WidgetType.VEHICLE_TIMELINE,
];
/** Widget types that read private records and so are not offered on team dashboards. */
const privateWidgetTypes = [WidgetType.CONFIGURED_RECORDS, WidgetType.RULE_WINDOW_RESULT];

export function availableWidgetTypes(manifests: WidgetManifest[], context: RuntimeContext) {
  return context.scope?.workspaceId
    ? manifests.filter((manifest) => !isOneOf(manifest.type, privateWidgetTypes))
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
      mode: isOneOf(manifest.type, equipmentWidgetTypes)
        ? DashboardScopeMode.UNBOUND
        : DashboardScopeMode.DYNAMIC,
    },
    query: { rows: DEFAULT_ROW_LIMIT },
    presentation: visualization ? { visualization } : {},
    navigation: {},
    payload: {},
  };
}
