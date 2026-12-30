import { useEffect, useState, useRef, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { useParams, useSearchParams, Link, useNavigate } from "react-router-dom";
import { z } from "zod";
import {
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  ArrowDown,
  ArrowUpRight,
  RefreshCw,
  SlidersHorizontal,
  Ellipsis,
  Clock3,
  Radio,
  TriangleAlert,
  Activity,
  CalendarDays,
  X,
  Plus,
  Minus,
  MessagesSquare,
  ChevronRight,
} from "lucide-react";
import { DeviceDetailsPage } from "./src/pages/DeviceDetailsPage";
import { useTaskEvidence } from "./src/aiAgent/taskEvidence";
import { DashboardCanvas } from "./src/features/dashboards/components/DashboardCanvas";
import { blankDashboard, columns } from "./src/features/dashboards/model/dashboardLayout";
import type { DashboardDefinition } from "./src/dashboards/dashboardsApi";
import { MaintenanceStatus } from "./src/maintenance/maintenanceContract";
import type { AlertResponse } from "./src/alerts/alertsApi";
import { Fresh, Tab, stamp, typeName } from "./devices-review-model";
import {
  Anchor,
  Block,
  CardView,
  Example,
  Popup,
  Span,
  Step,
  critical,
  date,
  defaultBlocks,
  durations,
  examples,
  fmt,
  label,
  loadCard,
  readingLimit,
  readPreferences,
  type Snapshot,
  unit,
} from "./device-card-model";
import { Plot } from "./device-card-plot";
import common from "./devices-review.ru.json";
import r from "./device-card.ru.json";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";

const outer = window.parent,
  bar = outer.document.getElementById("bar")!;
const overviewCount = 3,
  widgetRows = 5,
  widgetVersion = 1,
  gridColumns = 2;
const timeBoundaryMs = 1,
  deviceBase = "/devices/",
  vehicleCode = "VEHICLE";
const fallback = "—";
enum ExtraTab {
  Simulation = "simulation",
  Movement = "movement",
}
export const cardRoute = "/devices/:deviceId";
export function initialDevice(params: URLSearchParams) {
  const example = z.nativeEnum(Example).safeParse(params.get("device"));
  if (example.success) return deviceBase + examples[example.data];
  const id = z.string().uuid().safeParse(params.get("device"));
  return id.success ? deviceBase + id.data : undefined;
}
function dashboard(blocks: Block[], id: string): DashboardDefinition {
  const widgets = blocks.map((type) => ({
    id: type,
    type,
    typeVersion: widgetVersion,
    title: r.blocks[type],
    binding: { deviceIds: [id] },
    query: {},
    presentation: { showTitle: false },
    navigation: {},
    payload: {},
  }));
  function positions(width: number) {
    const count = width === columns.mobile ? 1 : gridColumns;
    return widgets.map((w, i) => ({
      widgetId: w.id,
      x: ((i % count) * width) / count,
      y: Math.floor(i / count) * widgetRows,
      h: widgetRows,
      w: i === widgets.length - 1 && i % count === 0 ? width : width / count,
    }));
  }
  return {
    ...blankDashboard(r.title),
    widgets,
    layouts: {
      desktop: positions(columns.desktop),
      tablet: positions(columns.tablet),
      mobile: positions(columns.mobile),
    },
  };
}
function Dialog({
  title,
  close,
  children,
}: {
  title: string;
  close: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const el = ref.current!;
    el.showModal();
    return () => el.close();
  }, []);
  return (
    <dialog className="dc-dialog dc" ref={ref} aria-label={title} onCancel={close}>
      <div className="dc-inline">
        <h2>{title}</h2>
        <i />
        <button onClick={close} aria-label={r.cancel}>
          <X />
        </button>
      </div>
      {children}
    </dialog>
  );
}
function Arrange<T extends string>({
  all,
  initial,
  names,
  reset,
  limit = all.length,
  apply,
}: {
  all: T[];
  initial: T[];
  names: (v: T) => string;
  reset: T[];
  limit?: number;
  apply: (v: T[]) => void;
}) {
  const [items, setItems] = useState(initial);
  function move(i: number, offset: number) {
    const next = items.slice();
    next.splice(i, 1);
    next.splice(i + offset, 0, items[i]);
    setItems(next);
  }
  return (
    <>
      <h3>{r.visible}</h3>
      {items.map((v, i) => (
        <div className="dc-inline dc-order" key={v}>
          <b>
            {i + 1}. {names(v)}
          </b>
          <i />
          <button aria-label={r.up + " " + names(v)} disabled={!i} onClick={() => move(i, -1)}>
            <ArrowUp />
          </button>
          <button
            aria-label={r.down + " " + names(v)}
            disabled={i === items.length - 1}
            onClick={() => move(i, 1)}
          >
            <ArrowDown />
          </button>
          <button
            aria-label={r.remove + " " + names(v)}
            onClick={() => setItems(items.filter((k) => k !== v))}
          >
            <Minus />
          </button>
        </div>
      ))}
      <div className="dc-inline dc-options">
        {all
          .filter((v) => !items.includes(v))
          .map((v) => (
            <button
              key={v}
              disabled={items.length >= limit}
              onClick={() => setItems([...items, v])}
            >
              <Plus />
              {names(v)}
            </button>
          ))}
      </div>
      <div className="dc-inline">
        <button onClick={() => setItems(reset)}>{r.reset}</button>
        <i />
        <button className="dc-primary" disabled={!items.length} onClick={() => apply(items)}>
          {r.save}
        </button>
      </div>
    </>
  );
}
export function CardPage({
  menu,
  fit,
  setFit,
}: {
  menu: ReactNode;
  fit: boolean;
  setFit: (v: boolean) => void;
}) {
  const { deviceId = "" } = useParams();
  return <Review key={deviceId} id={deviceId} menu={menu} fit={fit} setFit={setFit} />;
}
function Review({
  id,
  menu,
  fit,
  setFit,
}: {
  id: string;
  menu: ReactNode;
  fit: boolean;
  setFit: (v: boolean) => void;
}) {
  const [query, setQuery] = useSearchParams(),
    navigate = useNavigate();
  const params = new URL(outer.location.href).searchParams;
  const [view, setView] = useState(
    z.nativeEnum(CardView).catch(CardView.Summary).parse(params.get("card")),
  );
  const [data, setData] = useState<Snapshot | null>(),
    [failure, setFailure] = useState(r.noAccess),
    [version, reload] = useState(0),
    [help, setHelp] = useState(false);
  const example = Object.values(Example).find((ex) => examples[ex] === id);
  const native = view === CardView.Current || query.has("tab") || query.has("setup");
  useEffect(() => {
    const url = new URL(outer.location.href);
    url.searchParams.set("device", example ?? id);
    url.searchParams.set("card", view);
    outer.history.replaceState(null, "", url);
  }, [view, id, example]);
  useEffect(() => {
    const controller = new AbortController();
    loadCard(id, controller.signal)
      .then((d) => {
        if (!controller.signal.aborted) setData(d);
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        setFailure(
          error instanceof ApiError && error.status === HttpStatus.TOO_MANY_REQUESTS
            ? r.busy
            : r.noAccess,
        );
        setData(null);
      });
    return () => controller.abort();
  }, [id, version]);
  function change(v: CardView) {
    setView(v);
    setQuery({});
    window.scrollTo(0, 0);
  }
  function refresh() {
    reload((n) => n + 1);
    setData(undefined);
  }
  const toolbar = createPortal(
    <div
      style={{ display: "contents" }}
      onClickCapture={(e) => {
        if (document.querySelector("dialog[open],[aria-modal=true]")) {
          e.preventDefault();
          e.stopPropagation();
        }
      }}
    >
      <strong>{r.title}</strong>
      {Object.values(CardView).map((v) => (
        <button key={v} aria-pressed={view === v && !query.has("tab")} onClick={() => change(v)}>
          {r.layouts[v]}
        </button>
      ))}
      <select
        aria-label={r.example}
        value={example ?? ""}
        onChange={(e) => {
          if (!document.querySelector("dialog[open],[aria-modal=true]"))
            void navigate(deviceBase + examples[z.nativeEnum(Example).parse(e.target.value)]);
        }}
      >
        {!example && (
          <option disabled value="">
            {data?.device.name ?? r.title}
          </option>
        )}
        {Object.values(Example).map((ex) => (
          <option key={ex} value={ex}>
            {r.examples[ex]}
          </option>
        ))}
      </select>
      {query.has("tab") && <button onClick={() => change(view)}>{r.return}</button>}
      <button onClick={() => navigate("/devices")}>← {r.list}</button>
      <label>
        <input type="checkbox" checked={fit} onChange={(e) => setFit(e.target.checked)} />
        {common.fit}
      </label>
      <button onClick={() => setHelp(true)}>{r.why}</button>
      <a href={deviceBase + id}>{r.original}</a>
    </div>,
    bar,
  );
  return (
    <>
      {toolbar}
      {help && (
        <Dialog title={r.review} close={() => setHelp(false)}>
          {r.help.map((text) => (
            <p key={text}>{text}</p>
          ))}
        </Dialog>
      )}
      {native && <DeviceDetailsPage />}
      {data ? (
        <CardContent {...{ data, view, refresh, change, native, menu }} />
      ) : (
        !native && (
          <div className="dc">
            <p>{data === null ? failure : r.loading}</p>
            {data === null && <button onClick={refresh}>{r.retry}</button>}
          </div>
        )
      )}
    </>
  );
}
function Evidence({ data, from, to }: { data: Snapshot; from: number; to: number }) {
  useTaskEvidence({
    names: { device: data.device.name, location: data.place },
    interval: { from: new Date(from).toISOString(), to: new Date(to).toISOString() },
  });
  return null;
}
function CardContent({
  data: d,
  view,
  refresh,
  change,
  native,
  menu,
}: {
  data: Snapshot;
  view: CardView;
  refresh: () => void;
  change: (v: CardView) => void;
  native: boolean;
  menu: ReactNode;
}) {
  const [prefs, setPrefs] = useState(() => readPreferences(d));
  const [metric, setMetric] = useState(prefs.keys[0] ?? ""),
    [span, setSpan] = useState(Span.Hour),
    [anchor, setAnchor] = useState(() =>
      d.latest &&
      d.fresh !== Fresh.Clock &&
      d.fresh !== Fresh.Absent &&
      new URL(outer.location.href).searchParams.get("period") === Anchor.Last
        ? Anchor.Last
        : Anchor.Now,
    );
  const [eventAt, setEventAt] = useState<number>();
  useEffect(() => {
    const url = new URL(outer.location.href);
    if (anchor === Anchor.Last) url.searchParams.set("period", Anchor.Last);
    else url.searchParams.delete("period");
    outer.history.replaceState(null, "", url);
  }, [anchor]);
  const [event, setEvent] = useState<AlertResponse>(),
    [popup, setPopup] = useState<Popup>(),
    [step, setStep] = useState(Step.Data),
    [periodOnly, setPeriodOnly] = useState(false);
  const panel = useRef<HTMLDivElement>(null);
  if (native) return null;
  const id = d.device.id,
    vehicle = d.device.type === vehicleCode;
  const fresh = d.fresh === Fresh.Recent,
    canArchive = !!d.latest && d.fresh !== Fresh.Clock && d.fresh !== Fresh.Absent;
  const end =
    anchor === Anchor.Last && d.latest
      ? Date.parse(d.latest.timestamp) + timeBoundaryMs
      : anchor === Anchor.Event && eventAt !== undefined
        ? eventAt + durations[span] / 2
        : d.now;
  const from = end - durations[span];
  const events =
    d.open?.filter((a) => Date.parse(a.createdAt) >= from && Date.parse(a.createdAt) < end) ?? [];
  const names = d.metrics.map((m) => m.key);
  const timeLabel = d.latest ? date(d.latest.timestamp) : fallback;
  const signalLabel = {
    [Fresh.Old]: r.stale,
    [Fresh.Recent]: r.fresh,
    [Fresh.Clock]: r.clock,
    [Fresh.Absent]: r.missing,
    [Fresh.Failed]: r.offline,
    [Fresh.Pending]: r.loading,
  }[d.fresh];
  const score = d.risk
    ? common.levels[d.risk.level] + " · " + d.risk.score + " " + r.riskScale
    : d.risk === null
      ? common.notCalculated
      : r.unavailable;
  const workLabel = d.next ? date(d.next.startAt) : d.work ? r.noUpcoming : r.unavailable;
  const alertLabel = d.open ? r.open + " · " + d.open.length : r.unavailable;
  function inspect(a: AlertResponse) {
    setEvent(a);
    setPopup(Popup.Alert);
  }
  function save(next: typeof prefs) {
    if (d.prefs) sessionStorage.setItem(d.prefs, JSON.stringify(next));
    setPrefs(next);
    setPopup(undefined);
  }
  function history() {
    setAnchor(Anchor.Last);
    if (view === CardView.Diagnosis) change(CardView.Chart);
    if (view === CardView.Widgets && !prefs.blocks.includes(Block.Plot)) change(CardView.Chart);
  }
  function chartAtEvent() {
    if (!event) return;
    setEventAt(Date.parse(event.createdAt));
    setAnchor(Anchor.Event);
    setPopup(undefined);
    setPeriodOnly(true);
    change(CardView.Chart);
  }
  const plot = (
    <Plot
      {...{
        id,
        metric,
        choices: names,
        from,
        to: end,
        span,
        anchor,
        events,
        canArchive,
        setMetric,
        setSpan,
        setAnchor,
        inspect,
      }}
    />
  );
  const work = (
    <section className="dc-panel">
      <div className="dc-inline">
        <CalendarDays />
        <h3>{r.work}</h3>
      </div>
      <p>
        {d.next?.status === MaintenanceStatus.ACTIVE ? r.active : r.next}:{" "}
        <b>{d.next?.title ?? workLabel}</b>
      </p>
      {d.next && <small>{workLabel}</small>}
      {d.past && (
        <p>
          {r.past} · {d.past.title}
          <small>{date(d.past.endAt)}</small>
        </p>
      )}
      <Link to={"?tab=" + Tab.Maintenance}>
        {r.calendar}
        <ArrowUpRight />
      </Link>
    </section>
  );
  const risk = (
    <section className="dc-panel">
      <div className="dc-inline">
        <Activity />
        <h3>{r.risk}</h3>
      </div>
      <h2>{score}</h2>
      {d.risk && (
        <small>
          {r.riskAt} {date(d.risk.calculatedAt)}
        </small>
      )}
      <p>{r.riskNote}</p>
      <Link to={"?tab=" + Tab.Analytics}>
        {r.reviewRisk}
        <ArrowUpRight />
      </Link>
    </section>
  );
  const sources = (
    <section className="dc-panel">
      <div className="dc-inline">
        <Radio />
        <h3>{r.sources}</h3>
      </div>
      <p>{r.sourceTip}</p>
      {d.sources?.length ? (
        d.sources.map((s) => {
          const fields = d.fields
            ?.filter((f) => f.sourceId === s.id || f.sourceId === s.externalId)
            .sort((a, b) => Date.parse(b.recordedAt) - Date.parse(a.recordedAt));
          return (
            <div className="dc-source" key={s.id}>
              <b>{s.externalId}</b>
              <small>
                {s.protocol} ·{" "}
                {fields?.length
                  ? r.origin + " " + date(fields[0].recordedAt)
                  : fields
                    ? r.noFields
                    : r.unavailable}
              </small>
            </div>
          );
        })
      ) : (
        <p>{d.sources ? r.noSources : r.unavailable}</p>
      )}
      <Link to={"?tab=" + Tab.Configuration}>
        {r.configure}
        <ArrowUpRight />
      </Link>
    </section>
  );
  function alarms(wide = false) {
    const items = wide && periodOnly ? events : d.open;
    return (
      <section className="dc-panel dc-alarms">
        <div className="dc-inline">
          <h3>
            {r.alerts} · {d.open?.length ?? fallback}
          </h3>
          <i />
          <Link to={"?tab=" + Tab.Alerts}>
            {r.allAlerts}
            <ArrowUpRight />
          </Link>
        </div>
        {wide && (
          <div className="dc-seg">
            <button aria-pressed={!periodOnly} onClick={() => setPeriodOnly(false)}>
              {r.allTime}
            </button>
            <button aria-pressed={periodOnly} onClick={() => setPeriodOnly(true)}>
              {r.eventList} · {events.length}
            </button>
          </div>
        )}
        <div className="dc-alert-list">
          {items?.length ? (
            items.slice(0, wide ? items.length : overviewCount).map((a) => (
              <button key={a.id} onClick={() => inspect(a)}>
                <span className={critical(a) ? "dc-red" : "dc-amber"}>
                  {r.severity[a.severity]}
                </span>
                <b>{a.title}</b>
                <small>{stamp(a.createdAt)}</small>
                <ChevronRight />
              </button>
            ))
          ) : (
            <p>{!d.open ? r.unavailable : wide && periodOnly ? r.noEvents : r.none}</p>
          )}
        </div>
        <small>
          {r.critical} · {d.criticalCount ?? fallback}　 {r.ack} · {d.ack?.length ?? fallback}
        </small>
      </section>
    );
  }
  const values = (
    <section className="dc-panel dc-values">
      <div className="dc-inline">
        <h3>{r.last}</h3>
        <small>{timeLabel}</small>
        <i />
        <button disabled={!names.length} onClick={() => setPopup(Popup.Metrics)}>
          <SlidersHorizontal />
          {r.metrics}
        </button>
      </div>
      <div className="dc-metrics">
        {prefs.keys.map((key) => (
          <button
            key={key}
            aria-pressed={metric === key}
            onClick={() => {
              setMetric(key);
              if (view === CardView.Diagnosis) change(CardView.Chart);
              if (view === CardView.Widgets && !prefs.blocks.includes(Block.Plot))
                change(CardView.Chart);
            }}
          >
            <small>{label(key)}</small>
            <b>
              {fmt(d.metrics.find((m) => m.key === key)!.value)} <em>{unit(key)}</em>
            </b>
          </button>
        ))}
      </div>
      {!names.length && <p>{r.noMetric}</p>}
    </section>
  );
  const status = (
    <div className="dc-status">
      {[
        { name: r.signals, value: signalLabel, note: timeLabel, icon: Clock3, tab: Tab.Telemetry },
        {
          name: r.alerts,
          value: alertLabel,
          note:
            r.critical +
            " · " +
            (d.criticalCount ?? fallback) +
            "　" +
            r.ack +
            " · " +
            (d.ack?.length ?? fallback),
          icon: TriangleAlert,
          tab: Tab.Alerts,
        },
        {
          name: r.risk,
          value: score,
          note: d.risk ? r.riskAt + " " + date(d.risk.calculatedAt) : fallback,
          icon: Activity,
          tab: Tab.Analytics,
        },
        {
          name: r.work,
          value: d.next?.title ?? workLabel,
          note: d.next ? workLabel : d.past ? r.past + " · " + stamp(d.past.endAt) : r.calendar,
          icon: CalendarDays,
          tab: Tab.Maintenance,
        },
      ].map(({ name, value, note, icon: Icon, tab }) => (
        <Link key={tab} to={"?tab=" + tab}>
          <span>
            <Icon />
            {name}
          </span>
          <b
            className={
              tab === Tab.Alerts && d.criticalCount
                ? "dc-red"
                : tab === Tab.Telemetry && !fresh
                  ? "dc-amber"
                  : ""
            }
          >
            {value}
          </b>
          <small>{note}</small>
        </Link>
      ))}
    </div>
  );
  const blocks: Record<Block, ReactNode> = {
    [Block.Plot]: plot,
    [Block.Values]: values,
    [Block.Alarms]: alarms(),
    [Block.Service]: work,
    [Block.Sources]: sources,
    [Block.Score]: risk,
  };
  const tabs = [
    ...Object.values(Tab).map((tab) => ({ key: tab, name: common.tabs[tab] })),
    { key: ExtraTab.Simulation, name: r.simulation },
    ...(vehicle ? [{ key: ExtraTab.Movement, name: r.movement }] : []),
  ];
  return (
    <section className="dc" data-view={view} ref={panel}>
      {menu}
      <Evidence {...{ data: d, from, to: end }} />
      <Link to="/devices" className="dc-back">
        <ArrowLeft />
        {r.list}
      </Link>
      <div className="dc-inline dc-header">
        <div>
          <h1>{d.device.name}</h1>
          <small>
            {typeName(d.device.type)} · {d.place} · {r.status} ·{" "}
            {common.registration[d.device.status]}
          </small>
        </div>
        <i />
        {view === CardView.Widgets && (
          <button className="dc-primary" onClick={() => setPopup(Popup.Settings)}>
            <SlidersHorizontal />
            {r.choose}
          </button>
        )}
        <button
          title={r.helpAI}
          onClick={() => document.querySelector<HTMLButtonElement>(".assistant-button")?.click()}
        >
          <MessagesSquare />
          {r.ask}
        </button>
        <button onClick={refresh} title={r.refresh} aria-label={r.refresh}>
          <RefreshCw />
        </button>
        <button onClick={() => setPopup(Popup.Actions)} aria-label={r.more} title={r.more}>
          <Ellipsis />
        </button>
      </div>
      <nav className="dc-tabs">
        <span aria-current="page">{r.overview}</span>
        {tabs.map((t) => (
          <Link key={t.key} to={"?tab=" + t.key}>
            {t.name}
            {t.key === Tab.Alerts && d.open && <b>{d.open.length}</b>}
          </Link>
        ))}
      </nav>
      {!fresh && (
        <div className="dc-inline dc-notice">
          <Clock3 />
          <b>{signalLabel}</b>
          <span>{timeLabel}</span>
          <i />
          {id === examples[Example.Fridge] && <span>{r.demo}</span>}
          {canArchive &&
            (anchor !== Anchor.Last ||
              view === CardView.Diagnosis ||
              (view === CardView.Widgets && !prefs.blocks.includes(Block.Plot))) && (
              <button onClick={history}>{r.show}</button>
            )}
          <Link to={"?tab=" + Tab.Configuration}>
            {r.connect}
            <ArrowUpRight />
          </Link>
        </div>
      )}
      {view === CardView.Summary && (
        <>
          {status}
          {values}
          <div className="dc-pair">
            {plot}
            <div className="dc-stack">
              {alarms()}
              {work}
            </div>
          </div>
        </>
      )}
      {view === CardView.Chart && (
        <div className="dc-chart-layout">
          <div className="dc-stack">
            {plot}
            {values}
          </div>
          <div className="dc-stack">
            {alarms(true)}
            {risk}
          </div>
        </div>
      )}
      {view === CardView.Diagnosis && (
        <div className="dc-diagnosis">
          <section className="dc-panel">
            <h2>{r.plan}</h2>
            <p>{r.stepHint}</p>
            {Object.values(Step).map((s, i) => (
              <button key={s} aria-pressed={s === step} onClick={() => setStep(s)}>
                <strong>{i + 1}</strong>
                <span>
                  {r.steps[s]}
                  <small>
                    {
                      {
                        [Step.Data]: signalLabel,
                        [Step.Alerts]: alertLabel,
                        [Step.Risk]: score,
                        [Step.Work]: workLabel,
                      }[s]
                    }
                  </small>
                </span>
                <ChevronRight />
              </button>
            ))}
          </section>
          <div className="dc-stack">
            {step === Step.Data
              ? sources
              : step === Step.Alerts
                ? alarms(true)
                : step === Step.Risk
                  ? risk
                  : work}
            {values}
            <button className="dc-next" onClick={() => change(CardView.Chart)}>
              {r.openChart}
              <ArrowRight />
            </button>
          </div>
        </div>
      )}
      {view === CardView.Widgets && (
        <>
          {status}
          <DashboardCanvas
            definition={dashboard(prefs.blocks, id)}
            previewBreakpoint="desktop"
            panels={[]}
            stale={false}
            onRetry={refresh}
            renderWidget={(w) => blocks[z.nativeEnum(Block).parse(w.type)]}
          />
        </>
      )}
      {popup !== undefined && (
        <Dialog
          title={
            popup === Popup.Settings
              ? r.editor
              : popup === Popup.Metrics
                ? r.chooseMetric
                : popup === Popup.Alert
                  ? r.alertDetail
                  : r.more
          }
          close={() => setPopup(undefined)}
        >
          {popup === Popup.Settings && (
            <>
              <p>{r.editorHint}</p>
              <Arrange
                all={Object.values(Block)}
                initial={prefs.blocks}
                names={(v) => r.blocks[v]}
                reset={defaultBlocks}
                apply={(blocks) => save({ ...prefs, blocks })}
              />
            </>
          )}
          {popup === Popup.Metrics && (
            <Arrange
              all={names}
              initial={prefs.keys}
              names={label}
              reset={names.slice(0, readingLimit)}
              limit={readingLimit}
              apply={(keys) => {
                save({ ...prefs, keys });
                if (!keys.includes(metric)) setMetric(keys[0]);
              }}
            />
          )}
          {popup === Popup.Alert && event && (
            <>
              <p className={critical(event) ? "dc-red" : "dc-amber"}>
                {r.severity[event.severity]} · {date(event.createdAt)}
              </p>
              <h3>{event.title}</h3>
              <p>{event.description}</p>
              <div className="dc-inline">
                <button className="dc-primary" onClick={chartAtEvent}>
                  {r.atEvent}
                </button>
                <Link onClick={() => setPopup(undefined)} to={"?tab=" + Tab.Alerts}>
                  {r.allAlerts}
                </Link>
              </div>
            </>
          )}
          {popup === Popup.Actions && (
            <>
              <p>{r.manageNote}</p>
              <p>{r.recalculateInfo}</p>
              <div className="dc-inline">
                <Link to={"?tab=" + Tab.Configuration} onClick={() => setPopup(undefined)}>
                  {common.tabs.configuration}
                </Link>
                <i />
                <button
                  onClick={() => {
                    setPopup(undefined);
                    change(CardView.Current);
                  }}
                >
                  {r.manageOpen}
                  <ArrowUpRight />
                </button>
              </div>
            </>
          )}
        </Dialog>
      )}
    </section>
  );
}
