import React, { useEffect, useState, useSyncExternalStore } from "react";
import { createRoot } from "react-dom/client";
import { MemoryRouter } from "react-router-dom";
import {
  ArrowUpRight,
  ChevronLeft,
  Maximize2,
  Pin,
  RefreshCw,
  SlidersHorizontal,
  TrendingUp,
} from "lucide-react";
import { languageReady } from "./src/i18n";
import "./src/app/styles.css";
import "./src/app/console.css";
import "./src/features/dashboards/dashboard.css";
import "./widget-preview.css";
import { me } from "./src/auth/authApi";
import { isAuthenticated, sessionIdentityRevision, subscribeSession } from "./src/api/client";
import {
  DashboardMetadataStatus,
  getDashboard,
  getDashboardPreferences,
  type DashboardView,
  type DashboardDefinition,
  type DashboardWidget,
  type RuntimeContext,
} from "./src/dashboards/dashboardsApi";
import type { WidgetType, WidgetQueryPanel } from "./src/dashboards/dashboardQueriesApi";
import { useDashboardQuery } from "./src/dashboards/useDashboardQuery";
import { DashboardCanvas } from "./src/features/dashboards/components/DashboardCanvas";
import { runtimeFromUrl } from "./src/features/dashboards/components/DashboardRuntimeControls";
import { columns } from "./src/features/dashboards/model/dashboardLayout";
import { WorkflowDraftProvider } from "./src/components/WorkflowDraftGuard";
import { MlModelFamily } from "./src/analytics/mlModelContract";
import { MlInferenceStatus } from "./src/analytics/predictionContract";
import ru from "./widget-preview.ru.json";
import { WorkspaceHome } from "./workspace-home";

const dashboardId = new URLSearchParams(location.search).get("id");
const homeSlots = 2,
  normalRows = 6,
  detailRows = 9;
const starters: readonly WidgetType[] = ["prediction-evidence", "time-series"];
const [forecastType] = starters;
enum Resource {
  Stale = "stale",
  Ready = "ready",
}
const riskPercent = new Intl.NumberFormat("ru", { style: "percent", maximumFractionDigits: 2 });
type Source = {
  view: DashboardView;
  definition: DashboardDefinition;
  actor: string;
  context: RuntimeContext;
};
function Summary({ panel }: { panel?: WidgetQueryPanel }) {
  const data = panel?.status === Resource.Ready ? panel.data : null;
  const items: unknown[] = Array.isArray(data?.rows) ? data.rows : [];
  let peak: { risk: number; id: string; days: number } | undefined;
  for (const row of items) {
    if (
      !row ||
      typeof row !== "object" ||
      !("failureRiskScore" in row) ||
      typeof row.failureRiskScore !== "number" ||
      !("modelFamily" in row) ||
      row.modelFamily !== MlModelFamily.FAILURE_PREDICTION ||
      !("predictionStatus" in row) ||
      row.predictionStatus !== MlInferenceStatus.TRAINED_MODEL ||
      !("deviceId" in row) ||
      typeof row.deviceId !== "string" ||
      !("horizonDays" in row) ||
      typeof row.horizonDays !== "number" ||
      row.horizonDays <= 0
    )
      continue;
    const risk = row.failureRiskScore;
    if (risk >= 0 && risk <= 1 && (!peak || risk > peak.risk))
      peak = { risk, id: row.deviceId, days: row.horizonDays };
  }
  const device = Array.isArray(data?.devices)
    ? data.devices.find((item) => item?.id === peak?.id)
    : null;
  if (!peak || !device?.name) return null;
  return (
    <div className="summary">
      <span className="symbol">
        <TrendingUp size={24} />
      </span>
      <div>
        <small>{ru.leader}</small>
        <strong>{device.name}</strong>
      </div>
      <div className="reading">
        <b>{riskPercent.format(peak.risk)}</b>
        <span>
          {ru.risk} {peak.days} {ru.days}
        </span>
      </div>
      <a target="_blank" rel="noopener" href={"/devices/" + encodeURIComponent(peak.id)}>
        {ru.inspect}
        <ArrowUpRight size={16} />
      </a>
    </div>
  );
}
function Board({ source }: { source: Source }) {
  const { actor, view, definition, context } = source;
  const widgets = definition.widgets;
  const key = ["homePreview", actor, view.dashboard.id, view.revision].join("/");
  const countKey = (id: string) => key + "/opens/" + id;
  const pinKey = (id: string) => key + "/pin/" + id;
  const [pinned, setPinned] = useState(() =>
    widgets.filter((w) => sessionStorage.getItem(pinKey(w.id))).map((w) => w.id),
  );
  const [expanded, expand] = useState<DashboardWidget>();
  const [picker, pick] = useState(false);
  const counts = (w: DashboardWidget) => Number(sessionStorage.getItem(countKey(w.id))) || 0;
  const defaults = starters.map((type) => widgets.find((w) => w.type === type));
  const unique = (list: (DashboardWidget | undefined)[]) =>
    Array.from(new Set(list.filter((item): item is DashboardWidget => !!item)));
  const ranked = unique([...defaults, ...widgets]).sort((a, b) => counts(b) - counts(a));
  const chosen = unique([...pinned.map((id) => widgets.find((w) => w.id === id)), ...ranked]).slice(
    0,
    homeSlots,
  );
  const shown = expanded ? [expanded] : chosen;
  const prediction = widgets.find((w) => w.type === forecastType);
  const request = unique([...shown, prediction]);
  const query = useDashboardQuery(
    view.dashboard.id,
    { revision: view.revision, runtimeContext: context, widgetIds: request.map((w) => w.id) },
    !!request.length,
  );
  const panels = query.data?.panels ?? [];
  const stale = query.status === Resource.Stale;
  function open(w: DashboardWidget) {
    sessionStorage.setItem(countKey(w.id), String(counts(w) + 1));
    pick(false);
    expand(w);
  }
  function toggle(w: DashboardWidget) {
    if (pinned.includes(w.id)) {
      sessionStorage.removeItem(pinKey(w.id));
      setPinned(pinned.filter((id) => id !== w.id));
    } else if (pinned.length < homeSlots) {
      sessionStorage.setItem(pinKey(w.id), w.id);
      setPinned([...pinned, w.id]);
    }
  }
  function pin(w: DashboardWidget) {
    const active = pinned.includes(w.id),
      disabled = !active && pinned.length >= homeSlots;
    const title = disabled ? ru.limit : active ? ru.unpin : ru.pin;
    return (
      <button
        type="button"
        disabled={disabled}
        aria-pressed={active}
        title={title}
        aria-label={title + " · " + w.title}
        onClick={() => toggle(w)}
      >
        <Pin size={16} />
      </button>
    );
  }
  const rows = expanded ? detailRows : normalRows;
  const positions = (width: number) =>
    shown.map((w, i) => ({
      widgetId: w.id,
      x: width === 1 ? 0 : (i * width) / shown.length,
      y: width === 1 ? i * rows : 0,
      w: width === 1 ? width : width / shown.length,
      h: rows,
    }));
  const canvas: DashboardDefinition = {
    ...definition,
    sections: [],
    screens: undefined,
    widgets: shown.map((w) => ({ ...w, presentation: { ...w.presentation, showTitle: true } })),
    layouts: {
      desktop: positions(columns.desktop),
      tablet: positions(columns.tablet),
      mobile: positions(columns.mobile),
    },
  };
  return (
    <div className="dashboard-viewer">
      <div className="topline">
        <a href={"/dashboards/" + view.dashboard.id} target="_blank" rel="noopener">
          {view.dashboard.name}
          <ArrowUpRight size={15} />
        </a>
        <div className="actions">
          {query.data && (
            <small>
              {ru.received} {new Date(query.data.returnedAt).toLocaleTimeString("ru")}
            </small>
          )}
          <button
            aria-label={ru.refresh}
            title={ru.refresh}
            disabled={query.refreshing}
            onClick={() => void query.refresh()}
          >
            <RefreshCw size={16} />
          </button>
        </div>
      </div>
      <div className="heading">
        <h1>{expanded ? ru.detail : picker ? ru.choose : ru.overview}</h1>
        {expanded || picker ? (
          <button
            onClick={() => {
              expand(undefined);
              pick(false);
            }}
          >
            <ChevronLeft size={16} />
            {ru.back}
          </button>
        ) : (
          <button onClick={() => pick(true)}>
            <SlidersHorizontal size={16} />
            {ru.settings}
          </button>
        )}
      </div>
      {query.error && <p role="alert">{query.error}</p>}
      {!widgets.length && <p>{ru.empty}</p>}
      {picker ? (
        <>
          <p>{ru.help}</p>
          <div className="catalog">
            {widgets.map((w) => (
              <div key={w.id}>
                <button className="name" onClick={() => open(w)}>
                  {w.title}
                  <Maximize2 size={14} />
                </button>
                <small>
                  {ru.opens} {counts(w)}
                </small>
                {pin(w)}
              </div>
            ))}
          </div>
        </>
      ) : (
        <>
          {!expanded && !stale && (
            <Summary panel={panels.find((p) => p.widgetId === prediction?.id)} />
          )}
          {shown.length > 0 && (
            <DashboardCanvas
              definition={canvas}
              panels={panels}
              stale={stale}
              onRetry={() => void query.refresh()}
              tools={(id) => {
                const w = shown.find((item) => item.id === id);
                return w ? (
                  <div className="actions">
                    {pin(w)}
                    {!expanded && (
                      <button
                        aria-label={ru.open + " · " + w.title}
                        title={ru.open}
                        onClick={() => open(w)}
                      >
                        <Maximize2 size={16} />
                      </button>
                    )}
                  </div>
                ) : null;
              }}
            />
          )}
          {!expanded && (
            <small className="hint">
              {pinned.length === homeSlots
                ? ru.fixed
                : ranked.some(counts)
                  ? ru.frequent
                  : ru.initial}
            </small>
          )}
        </>
      )}
    </div>
  );
}
function Load() {
  const [source, setSource] = useState<Source>();
  const [failed, fail] = useState(false);
  useEffect(() => {
    if (!dashboardId || !isAuthenticated()) {
      fail(true);
      return;
    }
    const controller = new AbortController();
    Promise.all([
      getDashboard(dashboardId, controller.signal),
      me(),
      getDashboardPreferences(controller.signal),
    ])
      .then(([view, profile, prefs]) => {
        if (controller.signal.aborted) return;
        const definition = view.definition;
        if (!definition || view.dashboard.status !== DashboardMetadataStatus.ACTIVE) {
          fail(true);
          return;
        }
        const defaults = Object.keys(prefs.defaultContext ?? {}).length
          ? prefs.defaultContext
          : definition.defaultContext;
        setSource({
          view,
          definition,
          actor: profile.id,
          context: runtimeFromUrl(new URLSearchParams(), defaults),
        });
      })
      .catch(() => {
        if (!controller.signal.aborted) fail(true);
      });
    return () => controller.abort();
  }, []);
  if (failed)
    return (
      <p>
        {ru.error}{" "}
        <a target="_blank" rel="noopener" href="/dashboards">
          {ru.catalog}
        </a>
      </p>
    );
  return source ? <Board source={source} /> : <p>{ru.loading}</p>;
}
function Preview() {
  const revision = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  return (
    <MemoryRouter>
      <WorkflowDraftProvider>
        {new URLSearchParams(location.search).has("summary") && isAuthenticated() ? (
          <WorkspaceHome key={revision} />
        ) : (
          <Load key={revision} />
        )}
      </WorkflowDraftProvider>
    </MemoryRouter>
  );
}
document.addEventListener(
  "click",
  (event) => {
    const link = event.target instanceof Element ? event.target.closest("a") : null;
    if (link && !link.target && link.origin === location.origin) {
      event.preventDefault();
      window.open(link.href, "_blank", "noopener");
    }
  },
  true,
);
const root = document.getElementById("root");
if (root) void languageReady.then(() => createRoot(root).render(<Preview />));
