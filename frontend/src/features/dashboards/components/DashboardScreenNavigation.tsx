import { DashboardTimeMode, DashboardTimePreset } from "../../../dashboards/dashboardTimeContract";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import { IncidentMode } from "../../../dashboards/dashboardQueriesApi";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { Plus, MoreHorizontal } from "lucide-react";
import { useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { Dialog } from "../../../components/Dialog";
import {
  commandKey,
  type DashboardDefinition,
  type DashboardWidget,
} from "../../../dashboards/dashboardsApi";
import {
  addScreen,
  dashboardScreens,
  removeScreenPreservingWidgets,
} from "../model/dashboardScreens";
import { normalizeLayouts } from "../model/dashboardLayout";

const taskPanels: Record<
  string,
  { type: string; title: string; query?: Record<string, unknown> }[]
> = {
  Monitoring: [
    {
      type: "fleet-count",
      get title() {
        return t("features.registeredEquipmentAndFreshness");
      },
    },
    {
      type: "latest-value",
      get title() {
        return t("features.measuredValue");
      },
    },
    {
      type: "quality-and-freshness",
      get title() {
        return t("features.measurementAgeAndQuality");
      },
    },
  ],
  Analytics: [
    {
      type: "time-series",
      get title() {
        return t("features.measuredHistory");
      },
    },
    {
      type: "metric-summary",
      get title() {
        return t("features.fullIntervalSummary");
      },
    },
  ],
  Incidents: [
    {
      type: "incident-list",
      get title() {
        return t("features.currentIncidents");
      },
      query: { incidentMode: IncidentMode.ACTIVE, rows: 20 },
    },
    {
      type: "risk-list",
      get title() {
        return t("features.recordedHighOrUnknownRisk");
      },
      query: { rows: 20 },
    },
    {
      type: "maintenance-agenda",
      get title() {
        return t("features.upcomingMaintenance");
      },
      query: {
        time: {
          mode: DashboardTimeMode.RELATIVE,
          preset: DashboardTimePreset.NEXT_7_DAYS,
          timezone: "UTC",
        },
        rows: 20,
      },
    },
  ],
};
export function DashboardScreenNavigation({
  definition,
  activeId,
  onSelect,
  onEdit,
  disabled = false,
  children,
  toolbarTarget,
}: {
  definition: DashboardDefinition;
  activeId: string;
  onSelect: (id: string) => void;
  onEdit?: (next: DashboardDefinition) => void;
  disabled?: boolean;
  children: ReactNode;
  toolbarTarget?: HTMLElement | null;
}) {
  const { t } = useTranslation();
  const screens = dashboardScreens(definition);
  const active = screens.find((screen) => screen.id === activeId) ?? screens[0];
  const index = screens.findIndex((screen) => screen.id === active.id);
  const [settings, setSettings] = useState(false);
  const [adding, setAdding] = useState(false),
    [removing, setRemoving] = useState(false),
    [name, setName] = useState(t("features.newScreen")),
    [task, setTask] = useState("Blank");
  const panels = taskPanels[task] ?? [];
  const invalid =
    !name.trim() ||
    screens.some((screen) => screen.title.toLowerCase() === name.trim().toLowerCase()) ||
    definition.widgets.length + panels.length > 24;
  function create() {
    if (!onEdit || invalid) return;
    const id = commandKey();
    let next = addScreen(definition, name.trim(), id);
    const widgets: DashboardWidget[] = panels.map((panel) => ({
      id: commandKey(),
      type: panel.type,
      typeVersion: 1,
      title: panel.title,
      binding: {
        mode: ["latest-value", "time-series", "metric-summary"].includes(panel.type)
          ? DashboardScopeMode.UNBOUND
          : DashboardScopeMode.DYNAMIC,
      },
      query: panel.query ?? {},
      presentation: panel.type === "risk-list" ? { riskFilter: "HIGH_OR_UNKNOWN" } : {},
      navigation: {
        href:
          panel.type === "incident-list"
            ? "/alerts"
            : panel.type === "maintenance-agenda"
              ? "/maintenance"
              : "/devices",
      },
      payload: {},
    }));
    next = {
      ...next,
      widgets: [...next.widgets, ...widgets],
      screens: next.screens?.map((screen) =>
        screen.id === id ? { ...screen, widgetIds: widgets.map((widget) => widget.id) } : screen,
      ),
    };
    onEdit(normalizeLayouts(next));
    onSelect(id);
    setAdding(false);
  }
  function reorder(direction: -1 | 1) {
    const target = index + direction;
    if (!onEdit || target < 0 || target >= screens.length) return;
    const ordered = [...screens];
    [ordered[index], ordered[target]] = [ordered[target], ordered[index]];
    onEdit({ ...definition, screens: ordered });
  }
  function controls() {
    return (
      <div className="dashboard-screen-controls">
        <select
          aria-label={t("features.workingScreens")}
          title={t("features.selectWorkingScreen")}
          value={active.id}
          disabled={disabled}
          onChange={(event) => onSelect(event.target.value)}
        >
          {screens.map((screen) => (
            <option key={screen.id} value={screen.id}>
              {screen.title || t("features.untitledScreen")}
            </option>
          ))}
        </select>
        {onEdit ? (
          <>
            <button
              className="ghost-button"
              aria-label={t("features.addScreen")}
              title={t("features.addScreen")}
              disabled={disabled || screens.length >= 8}
              onClick={() => {
                setTask("Blank");
                setName(t("features.newScreen"));
                setAdding(true);
              }}
            >
              <Plus size={16} />
            </button>
            <button
              className="ghost-button"
              aria-label={t("features.screenSettings")}
              title={t("features.screenSettings")}
              disabled={disabled}
              onClick={() => setSettings(true)}
            >
              <MoreHorizontal size={16} />
            </button>
          </>
        ) : null}
      </div>
    );
  }
  return (
    <div
      className={`dashboard-working-screens${onEdit ? " dashboard-working-screens-editable" : ""}`}
    >
      {toolbarTarget ? createPortal(controls(), toolbarTarget) : controls()}
      <div role="tabpanel" aria-label={active.title}>
        {children}
      </div>
      {settings ? (
        <Dialog title={t("features.screenSettings")} side onClose={() => setSettings(false)}>
          <fieldset disabled={disabled}>
            <label>
              {t("features.screenTitle")}{" "}
              <input
                maxLength={80}
                required
                value={active.title}
                onChange={(event) =>
                  onEdit?.({
                    ...definition,
                    screens: screens.map((screen) =>
                      screen.id === active.id ? { ...screen, title: event.target.value } : screen,
                    ),
                  })
                }
              />
            </label>
            <div className="action-row">
              <button className="ghost-button" disabled={index === 0} onClick={() => reorder(-1)}>
                {t("features.moveScreenLeft")}
              </button>
              <button
                className="ghost-button"
                disabled={index === screens.length - 1}
                onClick={() => reorder(1)}
              >
                {t("features.moveScreenRight")}
              </button>
              <button
                className="ghost-button"
                disabled={screens.length < 2}
                onClick={() => (setSettings(false), setRemoving(true))}
              >
                {t("features.removeScreen")}
              </button>
            </div>
            <small>
              <Trans
                i18nKey="features.startingScreenScreenLabelsDescribeWorkTheyDoNot"
                values={{ value0: screens[0].title }}
              />
            </small>
          </fieldset>
        </Dialog>
      ) : null}
      {adding ? (
        <Dialog title={t("features.newWorkingScreen")} onClose={() => setAdding(false)}>
          <label>
            {t("features.screenName")}{" "}
            <input
              maxLength={80}
              required
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
          </label>
          <label>
            {t("features.startThisScreenFrom")}{" "}
            <select
              value={task}
              onChange={(event) => {
                setTask(event.target.value);
                setName(
                  event.target.value === "Blank" ? t("features.newScreen") : event.target.value,
                );
              }}
            >
              {["Blank", "Monitoring", "Analytics", "Incidents"].map((value) => (
                <option key={value}>{value}</option>
              ))}
            </select>
          </label>
          <p>{t("features.eachScreenHasItsOwnGraphsAndFieldsMeasurementPanels")}</p>
          <p>
            <Trans
              i18nKey="features.of24WidgetsAcrossAllScreensUpTo8Screens2"
              values={{ value0: definition.widgets.length + panels.length }}
            />
          </p>
          {invalid ? (
            <p role="alert">{t("features.chooseAUniqueNonemptyScreenNameWithinTheWidgetLimit")}</p>
          ) : null}
          <button className="primary-button" disabled={invalid} onClick={create}>
            {t("features.createWorkingScreen")}
          </button>
        </Dialog>
      ) : null}
      {removing ? (
        <Dialog
          title={t("features.removeValue", { value0: active.title })}
          onClose={() => setRemoving(false)}
        >
          <p>
            <Trans
              i18nKey="features.preserveWidgetsByMovingThemToUndoRestoresThe"
              values={{
                value0: active.widgetIds.length,
                value1: screens.find((screen) => screen.id !== active.id)?.title,
              }}
            />
          </p>
          <button
            className="primary-button"
            onClick={() => {
              const next = normalizeLayouts(removeScreenPreservingWidgets(definition, active.id));
              onEdit?.(next);
              onSelect(dashboardScreens(next)[0].id);
              setRemoving(false);
            }}
          >
            {t("features.removeScreenAndKeepWidgets")}
          </button>
        </Dialog>
      ) : null}
    </div>
  );
}
