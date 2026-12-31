import { subscribeSession } from "../../../api/client";
import type {
  Breakpoint,
  DashboardDefinition,
  DashboardGrid,
  Placement,
} from "../../../dashboards/dashboardsApi";
import { workingGrid } from "./dashboardGrid";
import { dashboardScreens, screenDefinition } from "./dashboardScreens";
import { resolveLayout } from "./dashboardLayout";

export type LayoutHint = Record<Breakpoint, { positions: Placement[]; grid: DashboardGrid }>;
const MAX_CACHED_LAYOUTS = 8;
const layouts = new Map<string, LayoutHint>();
subscribeSession(() => layouts.clear());
export function rememberDashboardLayout(
  id: string,
  definition: DashboardDefinition,
  screenId?: string | null,
) {
  const screen = screenDefinition(definition, screenId ?? dashboardScreens(definition)[0].id);
  const hint = Object.fromEntries(
    (["desktop", "tablet", "mobile"] as const).map((key) => {
      const grid = workingGrid(screen, key);
      return [
        key,
        {
          positions: resolveLayout(screen.widgets, screen.layouts[key] ?? [], key, grid.columns),
          grid,
        },
      ];
    }),
  ) as LayoutHint;
  layouts.delete(id);
  // A map iterates in insertion order, so the oldest layouts are removed first.
  for (const oldest of layouts.keys()) {
    if (layouts.size < MAX_CACHED_LAYOUTS) break;
    layouts.delete(oldest);
  }
  layouts.set(id, hint);
}
export const dashboardLayoutHint = (id: string) => layouts.get(id);
export const forgetDashboardLayout = (id: string) => layouts.delete(id);
