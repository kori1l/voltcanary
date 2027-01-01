import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { DashboardDefinition } from "../../../dashboards/dashboardsApi";
import {
  answerPreview,
  PREVIEW_WIDGET,
  previewDefinition,
  type PreviewWidgetId,
} from "../../../test/dashboardPreviewFixtures";
import { DashboardDefinitionPreview } from "./DashboardDefinitionPreview";

const COMPACT = "dashboard-value-compact";
const TITLE_FOR_READERS_ONLY = "sr-only";

beforeEach(() => {
  vi.spyOn(globalThis, "fetch").mockImplementation(answerPreview);
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

async function show(definition: DashboardDefinition = previewDefinition) {
  const view = render(
    <MemoryRouter>
      <DashboardDefinitionPreview definition={definition} />
    </MemoryRouter>,
  );
  await waitFor(() =>
    expect(view.container.querySelector(".vehicle-field-compact")).not.toBeNull(),
  );
  return view;
}
const card = (id: PreviewWidgetId) =>
  document.querySelector<HTMLElement>(`[data-dashboard-widget="${id}"]`)!;
const withPresentation = (id: PreviewWidgetId, presentation: Record<string, unknown>) => ({
  ...previewDefinition,
  widgets: previewDefinition.widgets.map((widget) =>
    widget.id === id
      ? { ...widget, presentation: { ...widget.presentation, ...presentation } }
      : widget,
  ),
});

it("keeps the value and its uncertainty in every one-row card", async () => {
  await show();
  for (const id of ["speed", "doors", "stop", "empty", "temperature"] as const)
    expect(card(id)).toHaveClass(COMPACT);
  expect(card("speed")).toHaveTextContent(/\d+ km\/h/);
  expect(within(card("speed")).queryByRole("status")).toBeNull();
  expect(card("doors")).toHaveTextContent("Closed");
  expect(within(card("doors")).getByRole("status")).toHaveTextContent("Stale");
  expect(card("stop").querySelector(".dashboard-primary-value")).toHaveAttribute(
    "title",
    expect.stringContaining("platform 14"),
  );
  expect(within(card("empty")).getByRole("status")).toHaveTextContent("No data");
  expect(card("temperature")).toHaveTextContent("-21.5");
});

it("leaves an explicitly expanded card expanded", async () => {
  await show(withPresentation("speed", { compact: false }));
  expect(card("speed")).not.toHaveClass(COMPACT);
});

it("offers the full evidence of a compact stale card through panel information", async () => {
  await show();
  await userEvent.click(
    within(card("doors")).getByRole("button", { name: "Information for Doors" }),
  );
  expect(within(screen.getByRole("dialog")).getByText("Read summary")).toBeVisible();
});

it("hides a title visually on every widget type and keeps it as the accessible name", async () => {
  await show({
    ...previewDefinition,
    widgets: previewDefinition.widgets.map((widget) => ({
      ...widget,
      presentation: { ...widget.presentation, showTitle: false },
    })),
  });
  for (const widget of previewDefinition.widgets) {
    const article = screen.getByRole("article", { name: widget.title });
    expect(within(article).getByRole("heading", { name: widget.title })).toHaveClass(
      TITLE_FOR_READERS_ONLY,
    );
  }
  cleanup();
  await show();
  expect(within(card("speed")).getByRole("heading")).not.toHaveClass(TITLE_FOR_READERS_ONLY);
});

it("hides map details on request while the position stays available as text", async () => {
  await show(withPresentation("map", { showMapDetails: true }));
  const detailed = card("map").textContent!.length;
  cleanup();
  await show();
  expect(card("map").textContent!.length).toBeLessThan(detailed);
  expect(card("map").querySelector(".vehicle-map-view")).not.toBeNull();
});

it("draws recorded boolean states with both labels and breaks the line at missing samples", async () => {
  await show();
  const chart = within(card("door-history")).getByRole("img");
  expect(chart).toHaveTextContent("Open");
  expect(chart).toHaveTextContent("Closed");
  expect(chart.querySelector("path")!.getAttribute("d")!.match(/M/g)).toHaveLength(2);
  expect(chart.querySelectorAll("circle")).toHaveLength(50);
});

it("lists recorded text states instead of drawing them", async () => {
  await show();
  expect(within(card("stop-history")).queryByRole("img")).toBeNull();
  expect(within(card("stop-history")).getAllByRole("listitem")).toHaveLength(50);
});

it("shows chart axes unless the review hides them", async () => {
  await show();
  const axis = () => card(PREVIEW_WIDGET.chart).querySelectorAll(".dashboard-diagram-axis text");
  expect(axis().length).toBeGreaterThan(0);
  cleanup();
  await show(withPresentation("chart", { showAxes: false }));
  expect(axis()).toHaveLength(0);
});

it("places widgets exactly as reviewed at every screen size", async () => {
  await show();
  for (const breakpoint of ["desktop", "tablet", "mobile"] as const) {
    await userEvent.selectOptions(
      screen.getByRole("combobox", { name: "Preview screen size" }),
      breakpoint,
    );
    for (const place of previewDefinition.layouts[breakpoint])
      expect(card(place.widgetId as PreviewWidgetId)).toHaveStyle({
        gridColumn: `${place.x + 1} / span ${place.w}`,
        gridRow: `${place.y + 1} / span ${place.h}`,
      });
  }
});
