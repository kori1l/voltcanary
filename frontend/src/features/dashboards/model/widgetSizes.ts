import { isOneOf } from "../../../shared/valueMembership";
import { WidgetType, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import type { Breakpoint } from "../../../dashboards/dashboardsApi";
import { columns } from "./dashboardLayout";

const manifestSizes = new Map<string, NonNullable<WidgetManifest["sizeConstraints"]>>();

export function registerManifestSizes(manifests: WidgetManifest[]) {
  for (const manifest of manifests)
    if (manifest.sizeConstraints)
      manifestSizes.set(`${manifest.type}:${manifest.typeVersion}`, manifest.sizeConstraints);
}

export function widgetSize(
  type: string,
  breakpoint: Breakpoint,
  version = 1,
  maxColumns = columns[breakpoint],
) {
  const size = manifestSizes.get(`${type}:${version}`);
  if (size)
    return {
      w: Math.min(
        maxColumns,
        size[
          breakpoint === "desktop"
            ? "desktopMinColumns"
            : breakpoint === "tablet"
              ? "tabletMinColumns"
              : "mobileMinColumns"
        ],
      ),
      h: size.minRows,
    };
  return { w: 1, h: 1 };
}

export function widgetDefaultSize(
  type: string,
  breakpoint: Breakpoint,
  version = 1,
  maxColumns = columns[breakpoint],
) {
  const minimum = widgetSize(type, breakpoint, version, maxColumns);
  if (type === WidgetType.VEHICLE_MAP)
    return { w: Math.max(minimum.w, Math.min(maxColumns, 6)), h: Math.max(minimum.h, 6) };
  const table = isOneOf(type, [
    WidgetType.CONFIGURED_RECORDS,
    WidgetType.INCIDENT_LIST,
    WidgetType.MAINTENANCE_AGENDA,
    WidgetType.RISK_LIST,
    WidgetType.LOCATION_MATRIX,
    WidgetType.VEHICLE_TIMELINE,
    WidgetType.TIME_SERIES,
    WidgetType.PREDICTION_EVIDENCE,
    WidgetType.PEAK_AND_RANKING,
  ]);
  return {
    w: Math.max(minimum.w, Math.min(maxColumns, table ? 6 : 3)),
    h: Math.max(minimum.h, table ? 5 : 3),
  };
}
