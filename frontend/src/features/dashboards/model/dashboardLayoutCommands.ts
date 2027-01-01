import { t } from "../../../i18n";
import { workingGrid } from "./dashboardGrid";
import type {
  Breakpoint,
  DashboardDefinition,
  DashboardWidget,
  Placement,
} from "../../../dashboards/dashboardsApi";
import { columns, overlaps, resolveLayout, normalizeLayouts, surface } from "./dashboardLayout";

function commitSurface(
  definition: DashboardDefinition,
  widgets: DashboardWidget[],
  placements: Placement[],
  breakpoint: Breakpoint,
) {
  const ids = new Set(widgets.map((widget) => widget.id));
  return {
    ...definition,
    layouts: {
      ...definition.layouts,
      [breakpoint]: [
        ...placements.sort((a, b) => a.y - b.y || a.x - b.x),
        ...(definition.layouts[breakpoint] ?? []).filter((position) => !ids.has(position.widgetId)),
      ],
    },
  };
}

function pin(
  widgets: DashboardWidget[],
  placements: Placement[],
  id: string,
  position: Placement,
  breakpoint: Breakpoint,
  anchorId?: string,
  maxColumns = columns[breakpoint],
) {
  const selected = widgets.find((widget) => widget.id === id);
  if (!selected) return placements;
  const result = resolveLayout([selected], [position], breakpoint, maxColumns);
  const neighbours = widgets
    .filter((widget) => widget.id !== id)
    .flatMap((widget) =>
      resolveLayout(
        [widget],
        placements.filter((item) => item.widgetId === widget.id),
        breakpoint,
        maxColumns,
      ),
    )
    .sort((a, b) =>
      a.widgetId === anchorId ? -1 : b.widgetId === anchorId ? 1 : a.y - b.y || a.x - b.x,
    );
  for (const original of neighbours) {
    const next = { ...original };
    while (result.some((item) => overlaps(item, next)))
      next.y = Math.max(
        ...result.filter((item) => overlaps(item, next)).map((item) => item.y + item.h),
      );
    result.push(next);
  }
  return result;
}

/** One grid step of a panel. */
export const MoveDirection = {
  UP: "up",
  DOWN: "down",
  LEFT: "left",
  RIGHT: "right",
} as const;
export type MoveDirection = (typeof MoveDirection)[keyof typeof MoveDirection];

export const RelativePosition = {
  ABOVE: "above",
  BELOW: "below",
  LEFT: "left",
  RIGHT: "right",
} as const;
export type RelativePosition = (typeof RelativePosition)[keyof typeof RelativePosition];

export function placeAtStart(
  definition: DashboardDefinition,
  id: string,
  breakpoint: Breakpoint,
): DashboardDefinition {
  const scoped = {
    ...definition,
    sections: definition.sections.map((section) => ({
      ...section,
      widgetIds: section.widgetIds.filter((value) => value !== id),
    })),
  };
  const widgets = surface(scoped, id),
    positions = resolveLayout(
      widgets,
      scoped.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(scoped, breakpoint, id).columns,
    );
  const position = positions.find((item) => item.widgetId === id);
  if (!position) return definition;
  return commitSurface(
    scoped,
    widgets,
    pin(
      widgets,
      positions,
      id,
      { ...position, x: 0, y: 0 },
      breakpoint,
      undefined,
      workingGrid(scoped, breakpoint, id).columns,
    ),
    breakpoint,
  );
}

export function relativePlacementReason(
  definition: DashboardDefinition,
  id: string,
  anchorId: string,
  direction: RelativePosition,
  breakpoint: Breakpoint,
): string | null {
  if (id === anchorId) return t("features.chooseAnotherWidgetAsTheAnchor");
  const widget = definition.widgets.find((widget) => widget.id === id),
    anchor = definition.widgets.find((widget) => widget.id === anchorId);
  if (!widget || !anchor) return t("features.chooseAnExistingAnchor");
  if (
    definition.screens?.length &&
    definition.screens.find((screen) => screen.widgetIds.includes(id))?.id !==
      definition.screens.find((screen) => screen.widgetIds.includes(anchorId))?.id
  )
    return t("features.moveTheWidgetToThisScreenBeforeChoosingIts");
  if (direction === RelativePosition.ABOVE || direction === RelativePosition.BELOW) return null;
  const selected = resolveLayout(
      surface(definition, id),
      definition.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(definition, breakpoint, id).columns,
    ).find((item) => item.widgetId === id),
    target = resolveLayout(
      surface(definition, anchorId),
      definition.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(definition, breakpoint, anchorId).columns,
    ).find((item) => item.widgetId === anchorId);
  if (!selected || !target) return t("features.chooseAnExistingAnchor");
  if (selected.w + target.w > workingGrid(definition, breakpoint, id).columns)
    return t("features.theseWidgetsNeedValueColumnsValueHasValueChoose", {
      value0: selected.w + target.w,
      value1: breakpoint,
      value2: workingGrid(definition, breakpoint, id).columns,
    });
  if (
    direction === RelativePosition.RIGHT &&
    target.x + target.w + selected.w > workingGrid(definition, breakpoint, id).columns
  )
    return t("features.noSpaceToTheRightAtThisWidthChoose");
  return null;
}

export function placeRelative(
  definition: DashboardDefinition,
  id: string,
  anchorId: string,
  direction: RelativePosition,
  breakpoint: Breakpoint,
): DashboardDefinition {
  if (relativePlacementReason(definition, id, anchorId, direction, breakpoint)) return definition;
  const targetSection = definition.sections.find((section) => section.widgetIds.includes(anchorId));
  const scoped = {
    ...definition,
    sections: definition.sections.map((section) => ({
      ...section,
      widgetIds: [
        ...section.widgetIds.filter((value) => value !== id),
        ...(section.id === targetSection?.id ? [id] : []),
      ],
    })),
  };
  const widgets = surface(scoped, anchorId),
    placements = resolveLayout(
      widgets,
      scoped.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(scoped, breakpoint, id).columns,
    );
  const placement = placements.find((item) => item.widgetId === id),
    anchor = placements.find((item) => item.widgetId === anchorId);
  if (!placement || !anchor) return definition;
  const selected = { ...placement };
  selected.x = Math.min(anchor.x, workingGrid(scoped, breakpoint, id).columns - selected.w);
  selected.y = direction === RelativePosition.BELOW ? anchor.y + anchor.h : anchor.y;
  if (direction === RelativePosition.RIGHT) selected.x = anchor.x + anchor.w;
  if (direction === RelativePosition.LEFT) {
    if (anchor.x >= selected.w) selected.x = anchor.x - selected.w;
    else {
      selected.x = 0;
      anchor.x = selected.w;
    }
  }
  return commitSurface(
    scoped,
    widgets,
    pin(
      widgets,
      placements,
      id,
      selected,
      breakpoint,
      anchorId,
      workingGrid(scoped, breakpoint, id).columns,
    ),
    breakpoint,
  );
}

export function moveWidget(
  definition: DashboardDefinition,
  id: string,
  direction: -1 | 1,
  breakpoint: Breakpoint,
) {
  const ordered = resolveLayout(
    surface(definition, id),
    definition.layouts[breakpoint] ?? [],
    breakpoint,
    workingGrid(definition, breakpoint, id).columns,
  ).sort((a, b) => a.y - b.y || a.x - b.x);
  const index = ordered.findIndex((item) => item.widgetId === id),
    target = index + direction;
  if (index < 0 || target < 0 || target >= ordered.length) return definition;
  return placeRelative(
    definition,
    id,
    ordered[target].widgetId,
    direction === -1 ? RelativePosition.ABOVE : RelativePosition.BELOW,
    breakpoint,
  );
}

export function resizeWidget(
  definition: DashboardDefinition,
  id: string,
  w: number,
  h: number,
  breakpoint: Breakpoint,
) {
  const widgets = surface(definition, id),
    placements = resolveLayout(
      widgets,
      definition.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(definition, breakpoint, id).columns,
    );
  const position = placements.find((item) => item.widgetId === id);
  if (!position) return definition;
  return commitSurface(
    definition,
    widgets,
    pin(
      widgets,
      placements,
      id,
      { ...position, w, h },
      breakpoint,
      undefined,
      workingGrid(definition, breakpoint, id).columns,
    ),
    breakpoint,
  );
}

export function shiftWidget(
  definition: DashboardDefinition,
  id: string,
  direction: -1 | 1,
  breakpoint: Breakpoint,
) {
  const widgets = surface(definition, id),
    placements = resolveLayout(
      widgets,
      definition.layouts[breakpoint] ?? [],
      breakpoint,
      workingGrid(definition, breakpoint, id).columns,
    );
  const position = placements.find((item) => item.widgetId === id);
  if (!position) return definition;
  return commitSurface(
    definition,
    widgets,
    pin(
      widgets,
      placements,
      id,
      {
        ...position,
        x: Math.max(
          0,
          Math.min(
            workingGrid(definition, breakpoint, id).columns - position.w,
            position.x + direction,
          ),
        ),
      },
      breakpoint,
      undefined,
      workingGrid(definition, breakpoint, id).columns,
    ),
    breakpoint,
  );
}

export function removeWidget(definition: DashboardDefinition, id: string) {
  return normalizeLayouts({
    ...definition,
    screens: definition.screens?.map((screen) => ({
      ...screen,
      widgetIds: screen.widgetIds.filter((value) => value !== id),
    })),
    widgets: definition.widgets.filter((widget) => widget.id !== id),
    sections: definition.sections.map((section) => ({
      ...section,
      widgetIds: section.widgetIds.filter((value) => value !== id),
    })),
  });
}
