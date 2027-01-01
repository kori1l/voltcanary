import { DashboardTimeMode, DashboardTimePreset } from "../../../dashboards/dashboardTimeContract";
import { workingGrid } from "./dashboardGrid";
import type {
  Breakpoint,
  DashboardDefinition,
  DashboardWidget,
  Placement,
} from "../../../dashboards/dashboardsApi";
import { widgetSize, widgetDefaultSize } from "./widgetSizes";

export const columns: Record<Breakpoint, number> = { desktop: 12, tablet: 6, mobile: 1 };

export function blankDashboard(name: string, description = ""): DashboardDefinition {
  return {
    schemaVersion: 1,
    name: name.trim(),
    description: description.trim(),
    defaultContext: {
      time: {
        mode: DashboardTimeMode.RELATIVE,
        preset: DashboardTimePreset.LAST_24_HOURS,
        timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      },
    },
    sections: [],
    widgets: [],
    layouts: { desktop: [], tablet: [], mobile: [] },
  };
}

export const overlaps = (a: Placement, b: Placement) =>
  a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;

/** Deterministic downward collision resolution; incomplete/legacy layouts stay readable. */
export function resolveLayout(
  widgets: DashboardWidget[],
  positions: Placement[],
  breakpoint: Breakpoint,
  maxColumns = columns[breakpoint],
): Placement[] {
  const result: Placement[] = [];
  for (const widget of widgets) {
    const saved = positions.find((item) => item.widgetId === widget.id);
    const minimum = widgetSize(widget.type, breakpoint, widget.typeVersion, maxColumns);
    const defaults = widgetDefaultSize(widget.type, breakpoint, widget.typeVersion, maxColumns);
    const w = Math.min(maxColumns, Math.max(minimum.w, saved?.w ?? defaults.w));
    const next: Placement = {
      widgetId: widget.id,
      x: Math.min(Math.max(0, saved?.x ?? 0), maxColumns - w),
      y: Math.max(0, saved?.y ?? 0),
      w,
      h: Math.min(100, Math.max(minimum.h, saved?.h ?? defaults.h)),
    };
    if (!saved) {
      const rows = [0, ...result.map((item) => item.y + item.h)].sort((a, b) => a - b);
      let placed = false;
      for (const y of rows) {
        for (let x = 0; x <= maxColumns - w; x++) {
          const candidate = { ...next, x, y };
          if (!result.some((item) => overlaps(item, candidate))) {
            next.x = x;
            next.y = y;
            placed = true;
            break;
          }
        }
        if (placed) break;
      }
    }
    while (result.some((item) => overlaps(item, next)))
      next.y = Math.max(
        ...result.filter((item) => overlaps(item, next)).map((item) => item.y + item.h),
      );
    result.push(next);
  }
  return result;
}

export function normalizeLayouts(definition: DashboardDefinition): DashboardDefinition {
  const layouts = { ...definition.layouts };
  for (const breakpoint of Object.keys(columns) as Breakpoint[])
    layouts[breakpoint] = layoutGroups(definition).flatMap((widgets) =>
      resolveLayout(
        widgets,
        layouts[breakpoint] ?? [],
        breakpoint,
        workingGrid(definition, breakpoint, widgets[0]?.id).columns,
      ),
    );
  return { ...definition, layouts };
}

/** Screens and sections are separate placement surfaces, never one giant grid. */
export function layoutGroups(definition: DashboardDefinition): DashboardWidget[][] {
  const screens =
    definition.screens?.length === 1
      ? [definition.widgets]
      : definition.screens?.length
        ? definition.screens.map((screen) =>
            definition.widgets.filter((widget) => screen.widgetIds.includes(widget.id)),
          )
        : [definition.widgets];
  return screens.flatMap((widgets) => {
    const assigned = new Set<string>();
    const sections = definition.sections.map((section) => {
      const group = widgets.filter(
        (widget) => section.widgetIds.includes(widget.id) && !assigned.has(widget.id),
      );
      group.forEach((widget) => assigned.add(widget.id));
      return group;
    });
    return [...sections, widgets.filter((widget) => !assigned.has(widget.id))].filter(
      (group) => group.length,
    );
  });
}

export function surface(definition: DashboardDefinition, id: string) {
  return layoutGroups(definition).find((group) => group.some((widget) => widget.id === id)) ?? [];
}
