import React, { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import {
  Bell,
  CalendarDays,
  Cpu,
  Maximize2,
  Minimize2,
  RefreshCw,
  SlidersHorizontal,
  ArrowUpRight,
} from "lucide-react";
import * as sessionClient from "./src/api/client";
import { me } from "./src/auth/authApi";
import { listWorkspaces } from "./src/features/workspaces/workspacesApi";
import { DeviceStatus, listDevices } from "./src/devices/devicesApi";
import {
  AlertResponseSeverity,
  AlertResponseStatus,
  listAlertPage,
  getAlertSummary,
  type AlertSummaryResponse,
} from "./src/alerts/alertsApi";
import { listMaintenanceOperations } from "./src/maintenance/maintenanceApi";
import {
  getDashboard,
  getDashboardPreferences,
  listDashboards,
  DashboardMetadataStatus,
  type DashboardDefinition,
  type DashboardMetadata,
  type DashboardView,
  type DashboardWidget,
} from "./src/dashboards/dashboardsApi";
import type { WidgetType } from "./src/dashboards/dashboardQueriesApi";
import { useDashboardQuery } from "./src/dashboards/useDashboardQuery";
import { DashboardCanvas } from "./src/features/dashboards/components/DashboardCanvas";
import { runtimeFromUrl } from "./src/features/dashboards/components/DashboardRuntimeControls";
import { columns } from "./src/features/dashboards/model/dashboardLayout";
import ru from "./widget-preview.ru.json";
import "./workspace-home.css";
import { HomeTemplates } from "./home-templates";

const pageSize = 100,
  weekDays = 7,
  visibleRows = 3,
  previewRows = 6,
  detailRows = 9;
const clock = new Intl.DateTimeFormat("ru", {
  day: "numeric",
  month: "short",
  hour: "2-digit",
  minute: "2-digit",
});
const starters: readonly WidgetType[] = ["time-series", "prediction-evidence"];
enum QueryState {
  Stale = "stale",
}
async function collect<T>(page: (offset: number) => Promise<T[]>) {
  const result: T[] = [];
  for (;;) {
    const rows = await page(result.length);
    result.push(...rows);
    if (rows.length < pageSize) return result;
  }
}
async function catalogue(signal: AbortSignal) {
  const items: DashboardMetadata[] = [];
  let cursor: string | undefined;
  do {
    const page = await listDashboards(DashboardMetadataStatus.ACTIVE, cursor, signal);
    items.push(...page.items.filter((d) => d.publishedRevision > 0));
    cursor = page.hasNext ? (page.nextCursor ?? undefined) : undefined;
  } while (cursor);
  return items;
}
function activeWorkspace(
  client: typeof sessionClient & { selectedOrganization?: () => string | null },
) {
  return client.selectedOrganization?.() ?? null;
}
async function load(signal: AbortSignal) {
  const org = activeWorkspace(sessionClient),
    now = new Date(),
    end = new Date(now);
  end.setDate(end.getDate() + weekDays);
  const [devices, alerts, work, boards, prefs, actor, space, critical] = await Promise.all([
    collect((offset) => listDevices({ limit: pageSize, offset }, signal)).catch(() => null),
    listAlertPage({ status: AlertResponseStatus.OPEN }, 0, visibleRows, signal).catch(() => null),
    collect((offset) =>
      listMaintenanceOperations(
        {
          from: now.toISOString(),
          to: end.toISOString(),
          includeCancelled: false,
          limit: pageSize,
          offset,
        },
        signal,
      ),
    ).catch(() => null),
    catalogue(signal).catch(() => null),
    getDashboardPreferences(signal).catch(() => null),
    me().catch(() => null),
    org
      ? listWorkspaces(signal)
          .then((items) => items.find((w) => w.id === org)?.name ?? ru.space)
          .catch(() => ru.space)
      : ru.personal,
    listAlertPage(
      { status: AlertResponseStatus.OPEN, severity: AlertResponseSeverity.CRITICAL },
      0,
      visibleRows,
      signal,
    ).catch(() => null),
  ]);
  const key = actor ? JSON.stringify(["workspace-home", actor.id, org]) : null;
  const rank = (board: DashboardMetadata) =>
    board.id === prefs?.defaultDashboardId ? 0 : prefs?.favorites.includes(board.id) ? 1 : 2;
  boards?.sort((a, b) => rank(a) - rank(b) || b.updatedAt.localeCompare(a.updatedAt));
  work?.sort((a, b) => Date.parse(a.startAt) - Date.parse(b.startAt));
  return { devices, alerts, work, boards, key, space, critical };
}
type Snapshot = Awaited<ReturnType<typeof load>>;
enum Layout {
  Original = "summary",
  Minimal = "minimal",
  Brief = "brief",
  Focus = "focus",
  Rings = "rings",
  Pulse = "pulse",
  Balance = "balance",
  Templates = "templates",
  Groups = "groups",
}
const host = window.parent.document.querySelector(".briefHost");
enum Period {
  Day = "day",
  Week = "week",
  Month = "month",
}
const periodDays = { [Period.Day]: 1, [Period.Week]: weekDays, [Period.Month]: 30 };
const dayMs = 86_400_000;
const shareFormat = new Intl.NumberFormat("ru", { style: "percent", maximumFractionDigits: 1 });
const otherLevels = [
  AlertResponseSeverity.HIGH,
  AlertResponseSeverity.WARNING,
  AlertResponseSeverity.INFO,
] as const;
const openFilter = { status: AlertResponseStatus.OPEN };
function groupTotals(summary: AlertSummaryResponse) {
  const critical = summary.bySeverity[AlertResponseSeverity.CRITICAL] ?? 0;
  const other = summary.total - critical;
  return {
    critical,
    other,
    total: summary.total,
    share: summary.total ? critical / summary.total : 0,
  };
}
const criticalFilter = { ...openFilter, severity: AlertResponseSeverity.CRITICAL };
async function getReview() {
  const open = await getAlertSummary(openFilter);
  const to = open.generatedAt;
  const from = new Date(Date.parse(to) - dayMs).toISOString();
  const [recent, critical] = await Promise.all([
    getAlertSummary({ from, to }),
    getAlertSummary(criticalFilter),
  ]);
  return { open, recent, critical };
}
export type Review = Awaited<ReturnType<typeof getReview>>;
export type HomeSnapshot = Snapshot;
function RefinedBrief({
  data,
  mode,
  review,
}: {
  data: Snapshot;
  mode: Layout;
  review?: Review | null;
}) {
  if (mode === Layout.Templates) return <HomeTemplates data={data} review={review} />;
  if (!review) return <p>{review === null ? ru.missing : ru.loading}</p>;
  const { open, recent, critical } = review;
  const totals = groupTotals(open);
  const names = new Map(data.devices?.map((device) => [device.id, device.name]));
  const affected = Object.entries(critical.byDevice)
    .filter(([, count]) => count > 0)
    .sort((a, b) => b[1] - a[1]);
  const sample = affected.slice(0, visibleRows);
  const name = (id: string) => names.get(id) ?? ru.unavailableName + " · " + id;
  const url = "/alerts?" + new URLSearchParams(criticalFilter);
  const all = "/alerts?" + new URLSearchParams(openFilter);
  const questions = [
    [
      ru.askRecent,
      [
        ru.fullDay,
        recent.total,
        ru.criticalCount,
        recent.bySeverity[AlertResponseSeverity.CRITICAL] ?? 0,
      ].join(" · "),
    ],
    [
      ru.askBreakdown,
      [
        ru.openTitleLabel + " · " + open.total,
        ...Object.values(AlertResponseSeverity).map(
          (level) => ru.severity[level] + " · " + (open.bySeverity[level] ?? 0),
        ),
      ].join(" — "),
    ],
    [
      ru.askDevices,
      [
        ru.affected + " · " + affected.length,
        ...sample.map(([id, count]) => name(id) + " · " + count),
      ].join(" — "),
    ],
  ];
  return (
    <div className="briefBody">
      <div className="briefByline">
        {ru.assistantLabel} · {data.space} <span>{clock.format(new Date(open.generatedAt))}</span>
      </div>
      {mode === Layout.Pulse && (
        <>
          <h1>{recent.total ? ru.pulseMore + " · " + recent.total : ru.pulseQuiet}</h1>
          <a className="coreLink" href={url} target="_blank" rel="noopener">
            {ru.openCritical} <strong>{totals.critical}</strong> <ArrowUpRight size={18} />
          </a>
          <div className="briefMetrics">
            <a target="_blank" rel="noopener" href={all}>
              {ru.allAlerts}
              <b>{open.total}</b>
            </a>
            <span>
              {ru.notCritical} <b>{totals.other}</b>
            </span>
            <a href="/maintenance" target="_blank" rel="noopener">
              {ru.planned}
              <b>{data.work?.length ?? "—"}</b>
            </a>
          </div>
        </>
      )}
      {mode === Layout.Balance && (
        <>
          <div className="ratioRow">
            <a
              className="alarmRing"
              href={all}
              target="_blank"
              rel="noopener"
              style={{
                background: totals.total
                  ? "conic-gradient(var(--criticalTone) " +
                    totals.share +
                    "turn,var(--otherTone) 0)"
                  : "#d7deea",
              }}
            >
              <span>
                <b>{open.total}</b>
                {ru.openCount}
              </span>
            </a>
            <div>
              <h1>{recent.total ? ru.pulseMore + " · " + recent.total : ru.pulseQuiet}</h1>
              <div className="splitKey">
                <a href={url} target="_blank" rel="noopener">
                  <i />
                  {ru.criticalGroup} <b>{totals.critical}</b>
                </a>
                <span>
                  <i />
                  {ru.otherGroup} <b>{totals.other}</b>
                </span>
              </div>
            </div>
          </div>
        </>
      )}
      {mode === Layout.Groups && (
        <>
          <h1>
            {ru.affected} · {affected.length}
          </h1>
          <div className="countStrip">
            {ru.openCritical} <b>{totals.critical}</b> <span>·</span> {ru.lastDay}{" "}
            <b>{recent.total}</b>
          </div>
          <div className="groupList">
            {sample.map(([id, count]) => (
              <a
                key={id}
                href={url + "&deviceId=" + encodeURIComponent(id)}
                target="_blank"
                rel="noopener"
              >
                <span>{name(id)}</span>
                <b>{count}</b>
                <ArrowUpRight size={16} />
              </a>
            ))}
            <a href={url} target="_blank" rel="noopener">
              {ru.criticalList}
              <ArrowUpRight size={16} />
            </a>
          </div>
        </>
      )}
      <div className="briefQuestions">
        {questions.map(([label, answer]) => (
          <button key={label} type="button" data-answer={answer}>
            {label}
          </button>
        ))}
      </div>
    </div>
  );
}
function AlarmReview({ space }: { space: string }) {
  const [period, choose] = useState(Period.Day);
  const [open, setOpen] = useState<AlertSummaryResponse | null>();
  const [recent, update] = useState<Partial<Record<Period, AlertSummaryResponse | null>>>({});
  useEffect(() => {
    let valid = true;
    getAlertSummary(openFilter)
      .then((result) => {
        if (valid) setOpen(result);
      })
      .catch(() => {
        if (valid) setOpen(null);
      });
    return () => {
      valid = false;
    };
  }, []);
  const current = recent[period];
  useEffect(() => {
    if (!open || current !== undefined) return;
    let valid = true;
    const to = open.generatedAt;
    const from = new Date(Date.parse(to) - dayMs * periodDays[period]).toISOString();
    getAlertSummary({ from, to })
      .catch(() => null)
      .then((result) => {
        if (valid) update((previous) => ({ ...previous, [period]: result }));
      });
    return () => {
      valid = false;
    };
  }, [open, current, period]);
  if (!open) return <p>{open === null ? ru.missing : ru.loading}</p>;
  const totals = groupTotals(open);
  const incoming = current && groupTotals(current);
  const describe = (value: ReturnType<typeof groupTotals>) =>
    [
      value.total,
      ru.criticalGroup + " · " + value.critical,
      ru.otherGroup + " · " + value.other,
    ].join(" — ");
  const url = "/alerts?" + new URLSearchParams(openFilter);
  return (
    <div className="alarmReview">
      <div className="briefByline">
        {ru.briefLabel} · {space}
      </div>
      <div className="alarmColumns">
        <section
          data-fact={ru.openTitleLabel}
          data-reply={ru.openTitleLabel + " · " + describe(totals)}
        >
          <h2>{ru.openTitleLabel}</h2>
          <div className="ringWithKey">
            <a
              className="alarmRing"
              title={
                totals.total
                  ? ru.criticalGroup + " · " + shareFormat.format(totals.share)
                  : ru.noAlertsHint
              }
              href={url}
              target="_blank"
              rel="noopener"
              style={{
                background: totals.total
                  ? "conic-gradient(var(--criticalTone) " +
                    totals.share +
                    "turn,var(--otherTone) 0)"
                  : "#e2e8f3",
              }}
            >
              <span>
                <b>{totals.total}</b>
                {ru.openCount}
              </span>
            </a>
            <div className="ringLegend">
              <a
                href={url + "&severity=" + AlertResponseSeverity.CRITICAL}
                target="_blank"
                rel="noopener"
              >
                <i />
                {ru.criticalGroup}
                <b>{totals.critical}</b>
              </a>
              <details>
                <summary>
                  <i />
                  {ru.otherGroup}
                  <b>{totals.other}</b>
                </summary>
                {otherLevels.map((level) => (
                  <a key={level} href={url + "&severity=" + level} target="_blank" rel="noopener">
                    {ru.otherLevels[level]}
                    <b>{open.bySeverity[level] ?? 0}</b>
                  </a>
                ))}
              </details>
            </div>
          </div>
        </section>
        <section
          data-fact={ru.newAlerts}
          data-reply={
            incoming
              ? ru.newAlerts +
                " · " +
                ru.periods[period] +
                " · " +
                describe(incoming) +
                ". " +
                ru.includingClosed
              : ru.missing
          }
        >
          <h2>{ru.newAlerts}</h2>
          <div className="periodChoice" role="group" aria-label={ru.periodLabel}>
            {Object.values(Period).map((p) => (
              <button key={p} type="button" aria-pressed={period === p} onClick={() => choose(p)}>
                {ru.periods[p]}
              </button>
            ))}
          </div>
          {incoming ? (
            <>
              <div className="incoming">
                <strong>{incoming.total}</strong>
                <div>
                  {incoming.total ? (
                    <>
                      <span>
                        {ru.criticalGroup} <b>{incoming.critical}</b>
                      </span>
                      <span>
                        {ru.otherGroup} <b>{incoming.other}</b>
                      </span>
                    </>
                  ) : (
                    ru.noneNew
                  )}
                </div>
              </div>
              <small>{ru.includingClosed}</small>
            </>
          ) : (
            <p>{current === null ? ru.missing : ru.loading}</p>
          )}
        </section>
      </div>
    </div>
  );
}
function layoutMode() {
  const layout = host?.closest(".landing")?.getAttribute("data-layout");
  return Object.values(Layout).find((value) => value === layout) ?? Layout.Original;
}
function Brief({ data, mode }: { data: Snapshot; mode: Layout }) {
  const { devices, alerts, critical, work } = data;
  const offline = devices?.filter((d) => d.status === DeviceStatus.OFFLINE);
  const important = critical?.totalElements ? critical : alerts;
  const event = important?.content[0];
  const name = devices?.find((d) => d.id === event?.deviceId)?.name;
  const forms = critical?.totalElements ? ru.criticalTitle : ru.openTitle;
  const plural = new Intl.PluralRules("ru").select(important?.totalElements ?? 0);
  const title = !important
    ? ru.missing
    : !important.totalElements
      ? ru.clearTitle
      : plural === "one"
        ? forms.one
        : plural === "few"
          ? forms.few
          : forms.many;
  const url =
    "/alerts?" +
    new URLSearchParams({
      status: AlertResponseStatus.OPEN,
      ...(critical?.totalElements ? { severity: AlertResponseSeverity.CRITICAL } : {}),
    });
  const eventText = event
    ? [name, event.description || event.title, clock.format(new Date(event.createdAt))]
        .filter(Boolean)
        .join(" · ")
    : title;
  const list = (values: string[]) =>
    [values.length > visibleRows ? ru.firstItems : null, ...values.slice(0, visibleRows)]
      .filter(Boolean)
      .join(" · ");
  const answers = [
    [ru.askAlarm, eventText],
    [
      ru.askFleet,
      offline ? (offline.length ? list(offline.map((d) => d.name)) : ru.noOffline) : ru.missing,
    ],
    [
      ru.askWeek,
      work
        ? work.length
          ? list(work.map((w) => clock.format(new Date(w.startAt)) + " " + w.title))
          : ru.noWork
        : ru.missing,
    ],
  ];
  return (
    <div className="briefBody">
      <div className="briefByline">
        {mode === Layout.Minimal ? ru.briefLabel : ru.assistantLabel} <span>·</span> {data.space}
      </div>
      <a className="briefHeadline" target="_blank" rel="noopener" href={url}>
        {!!important?.totalElements && (
          <strong className={critical?.totalElements ? "critical" : ""}>
            {important.totalElements}
          </strong>
        )}
        <span>{title}</span>
        <ArrowUpRight size={22} />
      </a>
      {mode !== Layout.Minimal && (
        <div className="briefEvent">
          {event ? (
            <>
              {name && (
                <>
                  {ru.firstCheck}{" "}
                  <a
                    href={"/devices/" + encodeURIComponent(event.deviceId)}
                    target="_blank"
                    rel="noopener"
                  >
                    {name}
                  </a>
                  .
                </>
              )}
              <div>
                {event.title} · {clock.format(new Date(event.createdAt))}
              </div>
            </>
          ) : (
            ru.emptyBrief
          )}
        </div>
      )}
      <div className="briefMetrics">
        <a target="_blank" rel="noopener" href={"/alerts?status=" + AlertResponseStatus.OPEN}>
          {ru.allAlerts} <b>{alerts?.totalElements ?? "—"}</b>
        </a>
        <a target="_blank" rel="noopener" href={"/devices?status=" + DeviceStatus.OFFLINE}>
          {ru.offline} <b>{offline?.length ?? "—"}</b>
        </a>
        <a target="_blank" rel="noopener" href="/maintenance">
          {ru.planned} <b>{work?.length ?? "—"}</b>
        </a>
      </div>
      <div className="briefQuestions">
        {answers.map(([label, value]) => (
          <button type="button" key={label} data-answer={value}>
            {label}
          </button>
        ))}
      </div>
    </div>
  );
}
function Overview({ data }: { data: Snapshot }) {
  const { devices, alerts, work } = data;
  const names = new Map(devices?.map((d) => [d.id, d.name]));
  return (
    <div className={work?.length === 0 ? "overviewGrid quietWeek" : "overviewGrid"}>
      <section>
        <a href="/alerts">
          <Bell />
          {ru.alerts}
          <strong>{alerts?.totalElements ?? "—"}</strong>
          <ArrowUpRight />
        </a>
        {alerts?.content.map((a) => (
          <a
            className="eventRow"
            href={"/devices/" + encodeURIComponent(a.deviceId)}
            key={a.id}
            title={a.description}
          >
            <span>
              <b>{names.get(a.deviceId) ?? a.title}</b>
              <small>{names.has(a.deviceId) ? a.title : ru.severity[a.severity]}</small>
            </span>
            <em
              className={
                a.severity === AlertResponseSeverity.CRITICAL ||
                a.severity === AlertResponseSeverity.HIGH
                  ? "urgent"
                  : undefined
              }
            >
              {ru.severity[a.severity]}
            </em>
            <time>{clock.format(new Date(a.createdAt))}</time>
          </a>
        ))}
        {!alerts?.content.length && <p>{alerts ? ru.noAlerts : ru.missing}</p>}
      </section>
      <section>
        <a href="/devices">
          <Cpu />
          {ru.devices}
          <strong>{devices?.length ?? "—"}</strong>
          <ArrowUpRight />
        </a>
        {devices ? (
          Object.values(DeviceStatus).map((status) => {
            const count = devices.filter((d) => d.status === status).length;
            return (
              <a key={status} className="fleetRow" href={"/devices?status=" + status}>
                <span className={status === DeviceStatus.OFFLINE && count ? "offline" : ""}>
                  {ru.status[status]}
                </span>
                <b>{count}</b>
              </a>
            );
          })
        ) : (
          <p>{ru.missing}</p>
        )}
      </section>
      <section>
        <a href="/maintenance">
          <CalendarDays />
          {ru.maintenance}
          <strong>{work?.length ?? "—"}</strong>
          <ArrowUpRight />
        </a>
        {work?.slice(0, visibleRows).map((w) => (
          <a key={w.id} href="/maintenance" className="eventRow">
            <span>
              <b>{w.title}</b>
              <small>
                {ru.devices} · {w.devices.length}
              </small>
            </span>
            <time>{clock.format(new Date(w.startAt))}</time>
          </a>
        ))}
        {!work?.length && <p>{work ? ru.noWork : ru.missing}</p>}
      </section>
    </div>
  );
}
function Native({
  view,
  definition,
  widget,
  large,
}: {
  view: DashboardView;
  definition: DashboardDefinition;
  widget: DashboardWidget;
  large: boolean;
}) {
  const query = useDashboardQuery(
    view.dashboard.id,
    {
      revision: view.revision,
      runtimeContext: runtimeFromUrl(new URLSearchParams(), definition.defaultContext),
      widgetIds: [widget.id],
    },
    true,
  );
  const layout = (w: number) => [
    { widgetId: widget.id, x: 0, y: 0, w, h: large ? detailRows : previewRows },
  ];
  const canvas: DashboardDefinition = {
    ...definition,
    sections: [],
    screens: undefined,
    widgets: [{ ...widget, presentation: { ...widget.presentation, showTitle: true } }],
    layouts: {
      desktop: layout(columns.desktop),
      tablet: layout(columns.tablet),
      mobile: layout(columns.mobile),
    },
  };
  return (
    <>
      {query.error && <p>{query.error}</p>}
      <DashboardCanvas
        definition={canvas}
        panels={query.data?.panels ?? []}
        stale={query.status === QueryState.Stale}
        onRetry={() => void query.refresh()}
      />
    </>
  );
}
function Slot({
  boards,
  scope,
  index,
  large,
  resize,
}: {
  boards: DashboardMetadata[];
  scope: string;
  index: number;
  large: boolean;
  resize: () => void;
}) {
  const key = scope + "/" + index;
  const [id, setId] = useState(
    () =>
      boards.find((b) => b.id === sessionStorage.getItem(key))?.id ??
      (boards[index] ?? boards[0]).id,
  );
  const [editing, edit] = useState(false);
  const [view, setView] = useState<DashboardView | null>();
  const [selected, select] = useState("");
  useEffect(() => {
    const c = new AbortController();
    setView(undefined);
    getDashboard(id, c.signal)
      .then((v) => {
        if (c.signal.aborted) return;
        const widgets = v.definition?.widgets ?? [];
        const saved = sessionStorage.getItem(key + "/" + id);
        const usageKey = (w: DashboardWidget) => JSON.stringify([scope, id, v.revision, w.id]);
        const opens = (w: DashboardWidget) => Number(sessionStorage.getItem(usageKey(w))) || 0;
        const frequent = widgets.filter(opens).sort((a, b) => opens(b) - opens(a))[0];
        const preferred =
          widgets.find((w) => w.id === saved) ??
          frequent ??
          widgets.find((w) => w.type === starters[index]) ??
          widgets[index] ??
          widgets[0];
        select(preferred?.id ?? "");
        setView(v);
      })
      .catch(() => {
        if (!c.signal.aborted) setView(null);
      });
    return () => c.abort();
  }, [id, key, index]);
  const definition = view?.definition;
  const widget = definition?.widgets.find((w) => w.id === selected);
  return (
    <section className="slot">
      <div className="sourceRow">
        <a href={"/dashboards/" + id}>
          {boards.find((b) => b.id === id)?.name}
          <ArrowUpRight size={14} />
        </a>
        <button
          title={ru.switch}
          aria-label={ru.switch}
          aria-expanded={editing}
          onClick={() => edit(!editing)}
        >
          <SlidersHorizontal size={16} />
        </button>
        <button
          title={large ? ru.close : ru.open}
          aria-label={large ? ru.close : ru.open}
          onClick={() => {
            if (!large && view && widget) {
              const usageKey = JSON.stringify([scope, id, view.revision, widget.id]);
              sessionStorage.setItem(
                usageKey,
                String((Number(sessionStorage.getItem(usageKey)) || 0) + 1),
              );
            }
            resize();
          }}
        >
          {large ? <Minimize2 size={16} /> : <Maximize2 size={16} />}
        </button>
      </div>
      {editing && (
        <div className="sourceSelect">
          <label>
            {ru.source}
            <select
              value={id}
              onChange={(e) => {
                setId(e.target.value);
                sessionStorage.setItem(key, e.target.value);
              }}
            >
              {boards.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            {ru.widget}
            <select
              value={selected}
              onChange={(e) => {
                select(e.target.value);
                sessionStorage.setItem(key + "/" + id, e.target.value);
                edit(false);
              }}
            >
              {definition?.widgets.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.title || ru.other}
                </option>
              ))}
            </select>
          </label>
        </div>
      )}
      {view && definition && widget ? (
        <Native
          key={id + widget.id}
          view={view}
          definition={definition}
          widget={widget}
          large={large}
        />
      ) : (
        <p>{view === undefined ? ru.loading : view ? ru.empty : ru.missing}</p>
      )}
    </section>
  );
}
export function WorkspaceHome() {
  const [mode, setMode] = useState(layoutMode);
  const refined =
    mode === Layout.Pulse ||
    mode === Layout.Balance ||
    mode === Layout.Groups ||
    mode === Layout.Templates;
  const [review, setReview] = useState<Review | null>();
  useEffect(() => {
    if (!refined || review !== undefined) return;
    let active = true;
    getReview()
      .catch(() => null)
      .then((result) => {
        if (active) setReview(result);
      });
    return () => {
      active = false;
    };
  }, [refined, review]);
  useEffect(() => {
    function change() {
      setMode(layoutMode());
      expand(undefined);
    }
    window.addEventListener("home-layout", change);
    return () => window.removeEventListener("home-layout", change);
  }, []);
  const [data, set] = useState<Snapshot>();
  const [large, expand] = useState<number>();
  const [generation, refresh] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal).then((value) => {
      if (controller.signal.aborted) return;
      set(value);
      const title = window.parent.document.querySelector(".space strong");
      if (title) title.textContent = value.space;
    });
    return () => controller.abort();
  }, [generation]);
  if (!data)
    return host && mode !== Layout.Original ? (
      createPortal(<p>{ru.loading}</p>, host)
    ) : (
      <p>{ru.loading}</p>
    );
  const { boards, key } = data;
  const brief =
    host && mode !== Layout.Original
      ? createPortal(
          refined ? (
            <RefinedBrief data={data} mode={mode} review={review} />
          ) : mode === Layout.Rings ? (
            <AlarmReview space={data.space} />
          ) : (
            <Brief mode={mode} data={data} />
          ),
          host,
        )
      : null;
  if (refined || mode === Layout.Minimal || mode === Layout.Brief || mode === Layout.Rings)
    return brief;
  return (
    <div
      className={
        mode === Layout.Focus
          ? "dashboard-viewer workspaceHome focusWidget"
          : "dashboard-viewer workspaceHome"
      }
    >
      {brief}
      {mode === Layout.Original && large === undefined && (
        <>
          <div className="workspaceTitle">
            <h1>{ru.home}</h1>
            <button
              title={ru.refresh}
              aria-label={ru.refresh}
              onClick={() => {
                set(undefined);
                refresh(generation + 1);
              }}
            >
              <RefreshCw size={16} />
            </button>
          </div>
          <Overview data={data} />
        </>
      )}
      {mode === Layout.Original && (
        <div className="workspaceTitle">
          <h2>{ru.widgets}</h2>
          <a href="/dashboards">{ru.catalog}</a>
        </div>
      )}
      <div className="slots">
        {boards?.length && key ? (
          (mode === Layout.Focus ? starters.slice(0, 1) : starters).map((type, index) =>
            large === undefined || large === index ? (
              <Slot
                key={type}
                boards={boards}
                scope={key}
                index={index}
                large={large === index}
                resize={() => expand(large === index ? undefined : index)}
              />
            ) : null,
          )
        ) : (
          <p>{boards && key ? ru.catalog : ru.missing}</p>
        )}
      </div>
    </div>
  );
}
