import { expect, it } from "vitest";
import { CapabilityValueType } from "../../../dashboards/dashboardCapabilityContract";
import { WidgetEvidenceKind } from "../../../dashboards/dashboardEvidenceContract";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { isWidgetConfigurationValid } from "./widgetConfigurationRules";

const choices = { fieldCompatible: true, metricSelected: true };

function manifest(binding: object = {}, valueTypes: string[] = [], resultType = "SERIES") {
  return {
    resultType,
    supported: true,
    capabilities: {
      valueTypes,
      binding: {
        modes: [DashboardScopeMode.FIXED, DashboardScopeMode.ALL],
        maxDevices: 2,
        sourceRequired: false,
        metricRequired: false,
        ...binding,
      },
    },
  } as unknown as WidgetManifest;
}
function widget(binding: DashboardWidget["binding"], query = {}, presentation = {}) {
  return { binding, query, presentation } as DashboardWidget;
}
const fixed = (...deviceIds: string[]) => ({ mode: DashboardScopeMode.FIXED, deviceIds });

it("accepts only distinct selected devices within the limit of the widget type", () => {
  const valid = (...ids: string[]) =>
    isWidgetConfigurationValid(widget(fixed(...ids)), manifest(), choices);
  expect(valid("a", "b")).toBe(true);
  expect(valid("a", "a")).toBe(false);
  expect(valid("a", "")).toBe(false);
  expect(valid("a", "b", "c")).toBe(false);
});

it("requires a device and a registered metric when the widget type needs one", () => {
  const needsMetric = manifest({ metricRequired: true });
  expect(isWidgetConfigurationValid(widget(fixed("a")), needsMetric, choices)).toBe(true);
  expect(isWidgetConfigurationValid(widget(fixed()), needsMetric, choices)).toBe(false);
  expect(
    isWidgetConfigurationValid(widget(fixed("a")), needsMetric, {
      ...choices,
      metricSelected: false,
    }),
  ).toBe(false);
});

it("requires a position source for each vehicle and a field for a value widget", () => {
  const map = manifest({ sourceRequired: true }, [CapabilityValueType.COORDINATES]);
  const value = manifest({ sourceRequired: true });
  const valid = (type: WidgetManifest, query: object, presentation = {}, ids = ["a"]) =>
    isWidgetConfigurationValid(widget(fixed(...ids), query, presentation), type, choices);
  expect(valid(map, { sourceId: "s" })).toBe(true);
  expect(valid(map, {})).toBe(false);
  expect(valid(map, { vehicleSources: { a: "s", b: "s" } }, {}, ["a", "b"])).toBe(true);
  expect(valid(map, { vehicleSources: { a: "s" } }, {}, ["a", "b"])).toBe(false);
  expect(valid(value, { sourceId: "s" }, { vehicleField: "speed" })).toBe(true);
  expect(valid(value, { sourceId: "s" })).toBe(false);
});

it("requires identifiers of a stored rule measure on a private dashboard", () => {
  const measure = manifest({}, [], WidgetEvidenceKind.RULE_WINDOW_RESULT);
  const id = "11111111-1111-1111-1111-111111111111";
  const valid = (binding: object, query: object) =>
    isWidgetConfigurationValid(widget(binding, query), measure, choices);
  expect(valid({}, { epoch: id, measure: id })).toBe(true);
  expect(valid({}, { epoch: id, measure: "x" })).toBe(false);
  expect(valid({ workspaceId: "team" }, { epoch: id, measure: id })).toBe(false);
});
