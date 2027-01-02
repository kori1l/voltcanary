import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import type {
  WidgetManifest,
  WidgetPresentationSetting,
} from "../../../dashboards/dashboardQueriesApi";
import { WidgetPresentationSettings } from "./WidgetPresentationSettings";
import { WidgetAppearanceSettings } from "./WidgetAppearanceSettings";
import i18n from "../../../i18n";
import { TestLanguage } from "../../../test/languages";
import ruFixtures from "../../../test/fixtures/ru.json";

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage(TestLanguage.English);
});

it("translates explicit catalogue keys on language change and preserves extension labels and values", async () => {
  await i18n.changeLanguage(TestLanguage.English);
  const change = vi.fn();
  render(
    <WidgetPresentationSettings
      manifest={manifest("future-widget", [
        {
          key: "compact",
          type: "AUTO_BOOLEAN",
          section: "APPEARANCE",
          group: "Value card",
          groupKey: "dashboards.widgetSettingGroups.valueCard",
          label: "Value card layout",
          labelKey: "dashboards.widgetSettings.compact.label",
          defaultValue: null,
          maxLength: null,
          choices: [
            {
              value: "auto",
              label: "Automatic — compact in small cards",
              labelKey: "dashboards.widgetSettings.compact.choice.auto",
            },
            {
              value: "true",
              label: "Compact — value and short status",
              labelKey: "dashboards.widgetSettings.compact.choice.true",
            },
            {
              value: "false",
              label: "Full — measurement details",
              labelKey: "dashboards.widgetSettings.compact.choice.false",
            },
          ],
        },
        {
          ...flag("extension", "Extension label", "APPEARANCE"),
          labelKey: "extension.missing.label",
          groupKey: "extension.missing.group",
          group: "Extension group",
        },
      ])}
      section="APPEARANCE"
      presentation={{ compact: true, extensionValue: "retained" }}
      onChange={change}
    />,
  );
  expect(screen.getByRole("combobox", { name: "Value card layout" })).toHaveValue("true");
  await act(async () => {
    await i18n.changeLanguage(TestLanguage.Russian);
  });
  const select = screen.getByRole("combobox", {
    name: ruFixtures["WidgetPresentationSettings.valueCardLabel"],
  });
  expect(select).toHaveValue("true");
  expect(
    screen.getByRole("heading", { name: ruFixtures["WidgetPresentationSettings.valueCardGroup"] }),
  ).toBeVisible();
  expect(
    screen.getByRole("option", { name: ruFixtures["WidgetPresentationSettings.compactChoice"] }),
  ).toHaveValue("true");
  expect(screen.getByRole("checkbox", { name: "Extension label" })).toBeVisible();
  expect(screen.getByRole("heading", { name: "Extension group" })).toBeVisible();
  fireEvent.change(select, { target: { value: "false" } });
  expect(change).toHaveBeenLastCalledWith({ compact: false, extensionValue: "retained" });
});

it("keeps explicit false distinct from automatic reset in the actual select control", () => {
  const change = vi.fn();
  render(
    <WidgetPresentationSettings
      manifest={manifest("future-widget", [
        {
          key: "compact",
          type: "AUTO_BOOLEAN",
          section: "APPEARANCE",
          group: "Layout",
          label: "Layout",
          defaultValue: null,
          maxLength: null,
          choices: [
            { value: "auto", label: "Automatic" },
            { value: "true", label: "Compact" },
            { value: "false", label: "Full" },
          ],
        },
      ])}
      section="APPEARANCE"
      presentation={{ compact: true, extension: "retained" }}
      onChange={change}
    />,
  );
  fireEvent.change(screen.getByRole("combobox", { name: "Layout" }), {
    target: { value: "false" },
  });
  expect(change).toHaveBeenLastCalledWith({ compact: false, extension: "retained" });
  fireEvent.change(screen.getByRole("combobox", { name: "Layout" }), { target: { value: "auto" } });
  expect(change).toHaveBeenLastCalledWith({ extension: "retained" });
});
const flag = (
  key: string,
  label: string,
  section: "GENERAL" | "APPEARANCE",
  fallback = false,
): WidgetPresentationSetting => ({
  key,
  label,
  section,
  group: section === "GENERAL" ? "Header" : "Map",
  type: "BOOLEAN",
  defaultValue: fallback,
  choices: [],
  maxLength: null,
});
const manifest = (type: string, settings: WidgetPresentationSetting[]): WidgetManifest => ({
  type,
  typeVersion: 1,
  title: type,
  resultType: "NOTE",
  supported: true,
  dependency: null,
  reducers: [],
  units: [],
  maxSeries: 0,
  maxDetailDevices: 0,
  maxRows: 50,
  timeBasis: "NONE",
  visualizations: ["line"],
  capabilities: {
    version: 1,
    dataKind: "DOMAIN_EVIDENCE",
    valueTypes: [],
    binding: { modes: [], maxDevices: 1, sourceRequired: false, metricRequired: false },
    visualizations: ["line"],
    settings,
  },
});

it.each(["vehicle-map", "time-series", "context-note", "future-widget"])(
  "offers the same common header setting for %s",
  (type) => {
    const change = vi.fn();
    render(
      <WidgetPresentationSettings
        manifest={{ type } as WidgetManifest}
        section="GENERAL"
        presentation={{ showTitle: true, legacyValue: "retained" }}
        onChange={change}
      />,
    );
    fireEvent.click(screen.getByRole("checkbox", { name: "Show panel title" }));
    expect(change).toHaveBeenCalledWith({ showTitle: false, legacyValue: "retained" });
    expect(
      screen.getByRole("checkbox", { name: "Show measurement details below the panel" }),
    ).toBeVisible();
  },
);

it("uses only the server's settings and visualization choices, including for a new type", () => {
  render(
    <WidgetAppearanceSettings
      widget={{
        id: "new",
        type: "future-widget",
        typeVersion: 1,
        title: "New",
        binding: { mode: "ALL" },
        query: {},
        presentation: {},
        navigation: {},
        payload: {},
      }}
      manifest={manifest("future-widget", [
        flag("showTitle", "Show panel title", "GENERAL"),
        flag("showMapNotices", "Map notices", "APPEARANCE", true),
      ])}
      onChange={() => {}}
    />,
  );
  expect(screen.getByRole("checkbox", { name: "Map notices" })).toBeChecked();
  expect(screen.queryByRole("checkbox", { name: "Show panel title" })).not.toBeInTheDocument();
  expect(screen.getByRole("option", { name: "Line" })).toBeInTheDocument();
  expect(screen.queryByRole("option", { name: "Pie" })).not.toBeInTheDocument();
  expect(screen.queryByText("Show calculation explanations")).not.toBeInTheDocument();
});
