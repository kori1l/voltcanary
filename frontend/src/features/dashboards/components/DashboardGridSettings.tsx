import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import type { Breakpoint, DashboardGrid } from "../../../dashboards/dashboardsApi";
import { gridDefaults } from "../model/dashboardGrid";
export function DashboardGridSettings({
  breakpoint,
  guides,
  disabled,
  onBreakpoint,
  onGuides,
  onCompact,
  settings = gridDefaults[breakpoint],
  onSettings,
}: {
  breakpoint: Breakpoint;
  guides: boolean;
  disabled: boolean;
  onBreakpoint: (value: Breakpoint) => void;
  onGuides: (value: boolean) => void;
  onCompact: () => void;
  settings?: DashboardGrid;
  onSettings?: (value: DashboardGrid) => void;
}) {
  const { t } = useTranslation();
  const [values, setValues] = useState({
    columns: String(settings.columns),
    rowHeight: String(settings.rowHeight),
    gap: String(settings.gap),
  });
  useEffect(
    () =>
      setValues({
        columns: String(settings.columns),
        rowHeight: String(settings.rowHeight),
        gap: String(settings.gap),
      }),
    [settings.columns, settings.rowHeight, settings.gap],
  );
  const bounds = { columns: [1, 48], rowHeight: [16, 160], gap: [0, 32] } as const;
  const valid = (Object.keys(bounds) as (keyof typeof bounds)[]).every(
    (key) =>
      /^\d+$/.test(values[key]) &&
      Number(values[key]) >= bounds[key][0] &&
      Number(values[key]) <= bounds[key][1],
  );
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (valid)
          onSettings?.({
            columns: Number(values.columns),
            rowHeight: Number(values.rowHeight),
            gap: Number(values.gap),
          });
      }}
    >
      <fieldset className="dashboard-grid-settings" disabled={disabled}>
        <legend>{t("features.workingGrid")}</legend>
        <label>
          {t("features.layout")}{" "}
          <select value={breakpoint} onChange={(e) => onBreakpoint(e.target.value as Breakpoint)}>
            <option value="desktop">{t("features.computer")}</option>
            <option value="tablet">{t("features.tablet")}</option>
            <option value="mobile">{t("features.phone")}</option>
          </select>
        </label>
        <div className="dashboard-grid-numeric">
          {(
            [
              ["columns", t("features.columns3")],
              ["rowHeight", t("features.rowHeightPx")],
              ["gap", t("features.spacingPx")],
            ] as const
          ).map(([key, label]) => (
            <label key={key}>
              {label}
              <input
                aria-label={label}
                type="number"
                required
                min={bounds[key][0]}
                max={bounds[key][1]}
                step={1}
                value={values[key]}
                onChange={(e) => setValues({ ...values, [key]: e.target.value })}
              />
              <small>
                {bounds[key][0]}–{bounds[key][1]}
              </small>
            </label>
          ))}
        </div>
        <button className="primary-button" type="submit" disabled={!valid || !onSettings}>
          {t("features.applyGridSize")}
        </button>
        <label className="dashboard-presentation-toggle">
          <input type="checkbox" checked={guides} onChange={(e) => onGuides(e.target.checked)} />{" "}
          {t("features.showGridGuides")}
        </label>
        <div
          className="dashboard-grid-diagram"
          style={{ gridTemplateColumns: `repeat(${settings.columns},1fr)` }}
          aria-label={t("features.valueColumns", { value0: settings.columns })}
        >
          {Array.from({ length: settings.columns }, (_, i) => (
            <span key={i} title={t("features.columnValue", { value0: i + 1 })}>
              {settings.columns <= 24 ? i + 1 : null}
            </span>
          ))}
        </div>
        <p>{t("features.dragAPanelHeaderToChooseItsPositionPullAn")}</p>
        <p>{t("features.gridSizeIsSavedForThisScreenAndLayoutReducing")}</p>
        <button type="button" className="ghost-button" onClick={onCompact}>
          {t("features.compactThisLayout")}
        </button>
        <small>{t("features.removesEmptyRowsInThisLayoutOnlyYouCanUndo")}</small>
      </fieldset>
    </form>
  );
}
