import { CompareChart } from "./device-compare";
import { useState, useEffect, useMemo, useRef, useSyncExternalStore, useId } from "react";
import { sessionIdentityRevision, subscribeSession } from "./src/api/client";
import type { Batch } from "./device-detail-data";
import { z } from "zod";
import {
  X,
  ChevronLeft,
  ChevronRight,
  ArrowRight,
  Undo2,
  ArrowUpRight,
  LocateFixed,
} from "lucide-react";
import {
  getDeviceBaseline,
  getDeviceRecommendations,
  type BaselineResponse,
  type RecommendationResponse,
} from "./src/analytics/analyticsApi";
import { listEffectiveAlertRules, type AlertRule } from "./src/alerts/alertsApi";
import { AlertRuleConditionType as Condition } from "./src/alerts/alertRuleContract";
import { MaintenanceStatus } from "./src/maintenance/maintenanceContract";
import type { PlotProps } from "./device-card-plot";
import { Span, durations, label, unit, fmt, date } from "./device-card-model";
import { minuteMs } from "./devices-review-model";
import { Csv, TimeTools, type WindowRange } from "./device-card-tools";
import { useSamples, useSummaries, iso, groupSamples, type Sample } from "./device-detail-data";
import { Trace, colors, type Guide } from "./device-detail-chart";
import r from "./device-card.ru.json";
import t from "./device-card-tabs.ru.json";
import l from "./device-detail.ru.json";
import "./device-detail.css";
import { Periods, Offset, initialOffset, offsetMs } from "./device-periods";
import periodText from "./device-periods.ru.json";
import { HeatView, initialHeat } from "./device-heat";
import heatText from "./device-heat.ru.json";
import {
  AlignedCharts,
  ExtraSignal,
  comparisonLimit,
  initialSignals,
  matchKey,
  type SignalData,
  doorsMetric,
  canAverage,
  displaySample,
  lastDoorOpening,
} from "./device-aligned";
export enum Layout {
  Original = "original",
  Bottom = "bottom",
  Side = "side",
}
enum Pane {
  Values = "values",
  Events = "events",
  Related = "related",
  Advice = "advice",
}
const shortIdLength = 8,
  compactIdLimit = 24;
function shortSource(source: string) {
  if (source.length <= compactIdLimit) return source;
  return source.slice(0, shortIdLength) + "…" + source.slice(-shortIdLength);
}
const detailParam = "detail",
  quarterMs = 15 * minuteMs,
  rowsPerPage = 25;
export function initialLayout() {
  return z
    .nativeEnum(Layout)
    .safeParse(new URL(window.parent.location.href).searchParams.get(detailParam)).data;
}
type SummaryProps = { plot: PlotProps; range: WindowRange; select: (key: string) => void };
export function SignalSummary({ plot, range, select }: SummaryProps) {
  const values = useSummaries(plot.id, plot.choices, range);
  return (
    <div className="dd-summary">
      <h3>{l.signals}</h3>
      <small>
        {l.scope} · {date(range.from)} — {date(range.to)}
      </small>
      <table>
        <thead>
          <tr>
            {[r.metric, l.last, r.max, r.average, r.points, r.gaps].map((k) => (
              <th key={k}>{k}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {plot.choices.map((key) => {
            const s = values[key];
            return (
              <tr key={key} onClick={() => select(key)} aria-selected={key === plot.metric}>
                <td>
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      select(key);
                    }}
                  >
                    {label(key)} {unit(key)}
                  </button>
                </td>
                {s?.count ? (
                  <>
                    {[s.lastValue, s.max, canAverage(key) ? s.average : null].map((v, i) => (
                      <td key={i}>{v == null ? "—" : fmt(v)}</td>
                    ))}
                    <td>{s.count}</td>
                    <td>{s.gapCount}</td>
                  </>
                ) : (
                  <td colSpan={5}>{s === null ? r.unavailable : s ? r.noData : l.loading}</td>
                )}
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
type DetailProps = {
  plot: PlotProps;
  layout: Layout;
  choose: (v: Layout) => void;
  close: () => void;
};
export function Detail({ plot, layout, choose, close }: DetailProps) {
  const actor = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  const cache = useMemo(() => new Map<string, Batch>(), [actor, plot.id]);
  const [metric, select] = useState(plot.metric);
  const [extra, setExtra] = useState(() => initialSignals(plot));
  const [collapsed, collapse] = useState(false);
  const panelId = useId();
  const panelHidden = layout === Layout.Side && collapsed;
  const available = plot.choices.filter((k) => k !== metric && !extra.includes(k));
  const [history, setHistory] = useState<{ window: WindowRange; offset?: number }[]>([
    { window: { from: plot.from, to: plot.to } },
  ]);
  const current = history[history.length - 1];
  const range = current.window;
  const [comparison, compare] = useState(initialOffset);
  const [heat, setHeat] = useState(initialHeat);
  const [periodSource, chooseSource] = useState<string>();
  const [pane, show] = useState(Pane.Values),
    [source, filter] = useState<string>(),
    [dots, toggleDots] = useState(true),
    [profile, toggleBase] = useState(true),
    [rulesOn, toggleRules] = useState(true),
    [eventsOn, toggleEvents] = useState(true),
    [workOn, toggleWork] = useState(true);
  const [base, setBase] = useState<BaselineResponse | null | undefined>(plot.baseline),
    [rules, setRules] = useState<AlertRule[] | null>(),
    [advice, setAdvice] = useState<RecommendationResponse[] | null>();
  const [checked, mark] = useState<string[]>([]);
  const { id, snapshot } = plot;
  useEffect(() => {
    let live = true;
    if (!plot.baseline)
      getDeviceBaseline(id)
        .then((v) => {
          if (live) setBase(v);
        })
        .catch(() => {
          if (live) setBase(null);
        });
    listEffectiveAlertRules(id)
      .then((v) => {
        if (live) setRules(v);
      })
      .catch(() => {
        if (live) setRules(null);
      });
    getDeviceRecommendations(id)
      .then((v) => {
        if (live) setAdvice(v);
      })
      .catch(() => {
        if (live) setAdvice(null);
      });
    return () => {
      live = false;
    };
  }, [id, plot.baseline]);
  const zoom = (next: WindowRange) => setHistory((old) => [...old, { window: next }]);
  const effectiveOffset =
    comparison === Offset.Day && range.to - range.from > durations[Span.Day]
      ? Offset.Previous
      : comparison;
  const shift = offsetMs(effectiveOffset, range, current.offset);
  const change = (key: string) => {
    chooseSource(undefined);
    setExtra((old) => old.map((k) => (k === key ? metric : k)));
    select(key);
    filter(undefined);
    show(Pane.Values);
  };
  const suffix = unit(metric) || (plot.metric === metric ? plot.wireUnit : undefined) || "";
  const limits = rules?.filter(
    (v) =>
      v.enabled &&
      v.metric === metric &&
      v.threshold != null &&
      (!v.thresholdUnit ||
        v.thresholdUnit === suffix ||
        (metric === plot.metric && v.thresholdUnit === plot.wireUnit)) &&
      (v.conditionType === Condition.ABOVE_THRESHOLD ||
        v.conditionType === Condition.BELOW_THRESHOLD),
  );
  const ref = base?.metric === metric && base.sampleCount ? base : undefined;
  const guides: Guide[] = [];
  if (profile && ref)
    guides.push(
      { name: t.mean, value: ref.mean, color: "#007967" },
      { name: t.p90, value: ref.p90, color: "#9151ad" },
    );
  if (rulesOn)
    limits?.forEach((v) =>
      guides.push({
        name: v.name + " · " + (v.conditionType === Condition.ABOVE_THRESHOLD ? l.above : l.below),
        value: v.threshold!,
        color: "#b04334",
      }),
    );
  const events = snapshot.open?.filter(
    (a) => Date.parse(a.createdAt) >= range.from && Date.parse(a.createdAt) < range.to,
  );
  const jobs = snapshot.work?.filter(
    (j) =>
      j.status !== MaintenanceStatus.CANCELLED &&
      Date.parse(j.startAt) < range.to &&
      Date.parse(j.endAt) > range.from,
  );
  const [eventId, focus] = useState<string>();
  const markers = eventsOn
    ? (events ?? []).map((e) => ({
        at: Date.parse(e.createdAt),
        title: e.title,
        open: () => {
          focus(e.id);
          collapse(false);
          show(Pane.Events);
        },
      }))
    : [];
  const work = workOn
    ? (jobs ?? []).map((j) => ({ from: Date.parse(j.startAt), to: Date.parse(j.endAt) }))
    : [];
  const rulesPath = "/alerts?view=rules&";
  const route =
    rulesPath +
    new URLSearchParams({ deviceId: id, metric, from: iso(range.from), to: iso(range.to) });
  const tools = (
    <>
      <div className="dc-inline dd-head">
        <h2>{snapshot.device.name}</h2>
        <select aria-label={l.change} value={metric} onChange={(e) => change(e.target.value)}>
          {plot.choices.map((k) => (
            <option key={k} value={k}>
              {label(k)} {unit(k)}
            </option>
          ))}
        </select>
        {!heat &&
          comparison === Offset.Off &&
          extra.map((k) => (
            <button
              key={k}
              aria-label={l.removeSignal + " · " + label(k)}
              onClick={() => setExtra(extra.filter((v) => v !== k))}
            >
              {label(k)} {unit(k)} <X />
            </button>
          ))}
        {!heat &&
          comparison === Offset.Off &&
          extra.length < comparisonLimit &&
          available.length > 0 && (
            <select
              className="da-add"
              aria-label={l.addSignal}
              value=""
              onChange={(e) => setExtra([...extra, e.target.value])}
            >
              <option disabled value="">
                ＋ {l.addSignal}
              </option>
              {available.map((k) => (
                <option key={k} value={k}>
                  {label(k)} {unit(k)}
                </option>
              ))}
            </select>
          )}
        <i />
        {!heat && comparison === Offset.Off && (
          <CompareChart
            device={snapshot.device}
            metric={metric}
            range={range}
            choices={plot.choices}
            source={source}
          />
        )}
        <div className="dc-seg">
          <button
            aria-pressed={!heat && comparison === Offset.Off}
            onClick={() => {
              setHeat(false);
              compare(Offset.Off);
            }}
          >
            {periodText.signals}
          </button>
          <button
            aria-pressed={!heat && comparison !== Offset.Off}
            onClick={() => {
              setHeat(false);
              if (comparison === Offset.Off) compare(Offset.Previous);
            }}
          >
            {periodText.compare}
          </button>
          <button aria-pressed={heat} onClick={() => setHeat(true)}>
            {heatText.title}
          </button>
        </div>
        <select
          className="da-layout"
          aria-label={l.layout}
          value={layout}
          onChange={(e) => choose(z.nativeEnum(Layout).parse(e.target.value))}
        >
          {Object.values(Layout).map((v) => (
            <option key={v} value={v}>
              {l.layouts[v]}
            </option>
          ))}
        </select>
        <button onClick={close} aria-label={l.close}>
          <X />
        </button>
      </div>
      {!heat && (
        <div className="dc-inline dd-period">
          <div className="dc-seg">
            {[quarterMs, ...Object.values(durations)].map((ms, i) => (
              <button
                key={ms}
                aria-pressed={range.to - range.from === ms}
                onClick={() => zoom({ from: range.to - ms, to: range.to })}
              >
                {i ? r.periods[Object.values(Span)[i - 1]] : l.quarter}
              </button>
            ))}
          </div>
          <TimeTools {...range} apply={zoom} />
          <b>
            {date(range.from)} — {date(range.to)}
          </b>
          {history.length > 1 && (
            <>
              <button onClick={() => setHistory(history.slice(0, -1))}>
                <Undo2 />
                {l.back}
              </button>
              <button onClick={() => setHistory([history[0]])}>{l.reset}</button>
            </>
          )}
          <i />
          <a href={route} target="_blank" rel="noreferrer">
            {l.rule}
            <ArrowUpRight />
          </a>
        </div>
      )}
    </>
  );
  const toggles = (
    <>
      <Switch name={l.points} value={dots} toggle={toggleDots} />
      <Switch
        name={l.alerts}
        count={events?.length}
        value={eventsOn}
        toggle={toggleEvents}
        hint={events ? l.noAlerts : r.unavailable}
      />
      <Switch
        name={l.work}
        count={jobs?.length}
        value={workOn}
        toggle={toggleWork}
        hint={jobs ? l.noWork : r.unavailable}
      />
      <Switch
        name={l.profile}
        count={ref ? 1 : 0}
        value={profile}
        toggle={toggleBase}
        hint={ref ? date(ref.calculatedAt) : l.noProfile}
      />
      <Switch
        name={l.rules}
        count={limits?.length}
        value={rulesOn}
        toggle={toggleRules}
        hint={limits?.length ? l.ruleHint : rules ? l.noRule : r.unavailable}
      />
    </>
  );
  const panels = (
    <>
      {pane === Pane.Related && (
        <>
          <p>{l.signalHint}</p>
          <SignalSummary plot={{ ...plot, metric }} range={range} select={change} />
        </>
      )}
      {pane === Pane.Events && (
        <>
          <p>{l.deviceEvents}</p>
          {!events?.length && <small>{events ? l.noAlerts : r.unavailable}</small>}
          {events?.map((a) => (
            <details key={a.id} open={eventId === a.id}>
              <summary>
                {date(a.createdAt)} · {a.title}
              </summary>
              <p>{a.description}</p>
            </details>
          ))}
          {!jobs?.length && <small>{jobs ? l.noWork : r.unavailable}</small>}
          {jobs?.map((j) => (
            <p key={j.id}>
              {j.title} · {date(j.startAt)} — {date(j.endAt)} · {t.workStates[j.status]}
            </p>
          ))}
        </>
      )}
      {pane === Pane.Advice && (
        <>
          <p>{l.latest}</p>
          {!advice?.length && (
            <small>{advice === null ? r.unavailable : advice ? l.noAdvice : l.loading}</small>
          )}
          {advice?.map((a) => (
            <details key={a.id}>
              <summary>
                {a.title} · {date(a.createdAt)}
              </summary>
              <p>{a.description}</p>
              <button disabled={checked.includes(a.id)} onClick={() => mark([...checked, a.id])}>
                {checked.includes(a.id) ? l.checked : l.check}
              </button>
            </details>
          ))}
        </>
      )}
    </>
  );
  return (
    <section
      className="dd"
      data-layout={layout}
      data-aligned={!heat && !shift && extra.length > 0}
      data-collapsed={panelHidden}
    >
      {tools}
      {heat ? (
        <HeatView
          key={JSON.stringify([actor, id, metric])}
          {...{ id, metric, cache, suffix, panelId, panelHidden }}
          end={range.to}
          side={layout === Layout.Side}
          togglePanel={() => collapse(!collapsed)}
          averageAllowed={canAverage(metric)}
          preferred={periodSource ?? source}
        />
      ) : (
        <Workspace
          key={JSON.stringify([actor, metric, range])}
          cache={cache}
          comparison={effectiveOffset}
          shift={shift}
          setOffset={(mode) => {
            compare(mode);
            setHistory((old) => [...old.slice(0, -1), { window: range }]);
          }}
          zoomPair={(next) => setHistory((old) => [...old, { window: next, offset: shift }])}
          averageAllowed={canAverage(metric)}
          periodSource={periodSource}
          chooseSource={chooseSource}
          extra={extra}
          panelId={panelId}
          panelHidden={panelHidden}
          togglePanel={() => collapse(!collapsed)}
          layout={layout}
          {...{
            id,
            metric,
            range,
            source,
            filter,
            pane,
            show,
            work,
            markers,
            guides,
            suffix,
            dots,
            zoom,
            toggles,
            panels,
          }}
        />
      )}
    </section>
  );
}
function Switch({
  name,
  count,
  value,
  toggle,
  hint,
}: {
  name: string;
  count?: number;
  value: boolean;
  toggle: (v: boolean) => void;
  hint?: string;
}) {
  const disabled = !!hint && !count;
  return (
    <label title={hint} aria-disabled={disabled}>
      <input
        type="checkbox"
        checked={!disabled && value}
        disabled={disabled}
        onChange={() => toggle(!value)}
      />
      {name}
      {count !== undefined && name !== l.profile ? " · " + count : ""}
    </label>
  );
}

type WorkspaceProps = Omit<
  React.ComponentProps<typeof Trace>,
  "groups" | "pick" | "selected" | "comparison"
> & {
  comparison: Offset;
  shift: number;
  setOffset: (v: Offset) => void;
  zoomPair: (next: WindowRange) => void;
  averageAllowed: boolean;
  periodSource?: string;
  chooseSource: (value: string) => void;
  panelId: string;
  panelHidden: boolean;
  togglePanel: () => void;
  layout: Layout;
  extra: string[];
  cache: Map<string, Batch>;
  id: string;
  metric: string;
  source?: string;
  filter: (v?: string) => void;
  pane: Pane;
  show: (v: Pane) => void;
  toggles: React.ReactNode;
  panels: React.ReactNode;
};
const allSources = "*",
  fileName = "measurements";
function Workspace({
  comparison,
  shift,
  setOffset,
  zoomPair,
  averageAllowed,
  periodSource,
  chooseSource,
  panelId,
  panelHidden,
  togglePanel,
  layout,
  extra,
  cache,
  id,
  metric,
  range,
  source,
  filter,
  pane,
  show,
  toggles,
  panels,
  ...trace
}: WorkspaceProps) {
  const { pending, failed, limited, load, cursor, rows } = useSamples(
    id,
    metric,
    range,
    cache,
    JSON.stringify([metric, range]),
  );
  const sources = useMemo(() => Array.from(new Set(rows.map((p) => p.sourceId ?? ""))), [rows]);
  const visible = useMemo(
    () => (source === undefined ? rows : rows.filter((p) => (p.sourceId ?? "") === source)),
    [source, rows],
  );
  const groups = useMemo(() => groupSamples(visible), [visible]);
  const [signals, updateSignals] = useState<Map<string, SignalData>>(() => new Map());
  const aligned = extra.map((key) => ({ key, data: signals.get(key) }));
  const [unmatched, setUnmatched] = useState<Sample>();
  const doors = aligned.find((s) => s.key === doorsMetric)?.data;
  const opening = doors && lastDoorOpening(doors.groups);
  const [selected, pin] = useState<Sample>(),
    [page, go] = useState(0);
  const row = useRef<HTMLTableRowElement>(null);
  useEffect(() => {
    if (!panelHidden && pane === Pane.Values) row.current?.scrollIntoView({ block: "nearest" });
  }, [selected, page, pane, panelHidden, layout]);
  const pick = (point: Sample) => {
    setUnmatched(undefined);
    pin(point);
    show(Pane.Values);
    go(Math.floor(visible.indexOf(point) / rowsPerPage));
  };
  const peak = visible.reduce<Sample | undefined>(
    (a, b) => (!a || b.value > a.value ? b : a),
    undefined,
  );
  const low = visible.reduce((a, b) => Math.min(a, b.value), Infinity);
  const mean = visible.reduce((sum, p) => sum + p.value, 0) / visible.length;
  const last = visible[visible.length - 1];
  const head = [
    l.local,
    l.utc,
    (extra.length ? label(metric) : r.fieldValue) + " " + trace.suffix,
    r.sourceFilter,
    l.quality,
    ...extra.map((key) => label(key) + " " + unit(key)),
  ];
  const cells = (p: Sample) => [
    new Date(p.at).toLocaleString("ru", {
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      fractionalSecondDigits: 3,
    }),
    p.timestamp,
    p.value,
    p.sourceId ?? l.missing,
    p.quality ?? l.unknown,
    ...aligned.map((s) => s.data?.index.get(matchKey(p))?.value ?? null),
  ];
  const slice = visible.slice(page * rowsPerPage, (page + 1) * rowsPerPage);
  const state = pending
    ? l.loading
    : failed
      ? limited
        ? l.limited
        : l.failed
      : source !== undefined
        ? l.emptySource
        : l.noValues;
  const pages = Math.ceil(visible.length / rowsPerPage);
  const panelControl = layout === Layout.Side && (
    <button
      className="dd-panel-toggle"
      aria-expanded={!panelHidden}
      aria-controls={panelId}
      aria-label={panelHidden ? l.showPanel : l.hidePanel}
      title={panelHidden ? l.showPanel : l.hidePanel}
      onClick={togglePanel}
    >
      <ArrowRight aria-hidden="true" />
      {panelHidden && <span>{shift ? periodText.summary : l.tabs[pane]}</span>}
    </button>
  );
  if (shift)
    return (
      <Periods
        key={shift}
        {...{
          id,
          metric,
          range,
          cache,
          comparison,
          shift,
          setOffset,
          averageAllowed,
          panelControl,
          panelId,
          panelHidden,
          chooseSource,
        }}
        source={periodSource ?? source}
        current={{ rows, cursor, pending, failed, limited, load }}
        zoom={zoomPair}
        suffix={trace.suffix}
      />
    );
  const locate = (point: Sample) => {
    const main = visible.find(
      (v) => v === point || (!!point.sourceId && matchKey(v) === matchKey(point)),
    );
    if (main) pick(main);
    else {
      pin(undefined);
      setUnmatched(point);
    }
  };
  return (
    <>
      {extra.map((key) => (
        <ExtraSignal key={key} metric={key} {...{ id, range, source, cache, updateSignals }} />
      ))}
      <div className="dc-inline dd-tools">
        <select
          aria-label={r.sourceFilter}
          value={source ?? allSources}
          onChange={(e) => {
            filter(e.target.value === allSources ? undefined : e.target.value);
            pin(undefined);
            setUnmatched(undefined);
            go(0);
          }}
        >
          <option value={allSources}>
            {l.all} · {sources.length}
          </option>
          {Array.from(new Set([...sources, ...(source === undefined ? [] : [source])])).map((s) => (
            <option key={s} value={s}>
              {s || l.missing}
            </option>
          ))}
        </select>
        {toggles}
        <i />
        {pending && <small>{l.loading}</small>}
        {failed && <span role="alert">{limited ? l.limited : l.failed}</span>}
        {(cursor || failed) && (
          <button disabled={pending} onClick={load}>
            {failed ? l.retry : l.more}
          </button>
        )}
        {doors && (
          <button
            disabled={!opening}
            title={opening ? l.lastOpening : l.noOpening}
            onClick={() => opening && locate(opening)}
          >
            {l.lastOpening}
          </button>
        )}
        <button disabled={!peak} onClick={() => peak && pick(peak)}>
          <LocateFixed />
          {l.peak}
        </button>
      </div>
      {cursor && <strong className="dd-warning">{l.partial}</strong>}
      <div className="dd-body">
        {panelControl}
        <div className="dd-main">
          <div className="dc-inline dd-legend" title={l.sourceHint}>
            {groups.map((g, i) => (
              <span
                key={g.source}
                title={g.source || l.missing}
                style={{ color: colors[i % colors.length] }}
              >
                ● {shortSource(g.source) || l.missing}
              </span>
            ))}
            {trace.guides.map((g, i) => (
              <b key={i} style={{ color: g.color }}>
                {g.name} · {fmt(g.value)} {trace.suffix}
              </b>
            ))}
          </div>
          {extra.length ? (
            <AlignedCharts
              {...trace}
              {...{ range, groups, metric, aligned }}
              selected={unmatched ?? selected}
              pick={locate}
            />
          ) : peak ? (
            <Trace {...trace} range={range} groups={groups} selected={selected} pick={pick} />
          ) : (
            <div className="dc-empty">{state}</div>
          )}
          {unmatched && extra.length > 0 && <small>{l.unmatched}</small>}
          {peak && (
            <div className="dd-stats">
              {[
                [l.last, last.value],
                [r.min, low],
                [r.average, canAverage(metric) ? mean : "—"],
                [r.max, peak.value],
              ].map(([key, v]) => (
                <span key={key}>
                  {key}
                  <b>{typeof v === "number" ? fmt(v) + " " + trace.suffix : v}</b>
                </span>
              ))}
              <span>
                {r.points}
                <b>{visible.length}</b>
              </span>
              <span title={l.step}>
                {r.gaps} ≈<b>{groups.reduce((s, g) => s + g.gaps, 0)}</b>
              </span>
            </div>
          )}
        </div>
        <div className="dd-details" id={panelId} inert={panelHidden} aria-hidden={panelHidden}>
          <div className="dd-tabs">
            {Object.values(Pane).map((v) => (
              <button key={v} aria-pressed={v === pane} onClick={() => show(v)}>
                {l.tabs[v]}
              </button>
            ))}
          </div>
          {pane === Pane.Values && (
            <div className="dc-inline dd-page">
              {extra.length > 0 && <small title={l.alignmentHint}>{l.aligned}</small>}
              <small>
                {l.samples} · {visible.length}
              </small>
              <i />
              {pages > 0 && (
                <>
                  <button aria-label={l.prev} disabled={!page} onClick={() => go(page - 1)}>
                    <ChevronLeft />
                  </button>
                  {page + 1} / {pages}
                  <button
                    aria-label={l.next}
                    disabled={page + 1 >= pages}
                    onClick={() => go(page + 1)}
                  >
                    <ChevronRight />
                  </button>
                </>
              )}
              <span title={l.csv}>
                <Csv head={head} rows={visible.map(cells)} name={fileName} />
              </span>
            </div>
          )}
          <div className="dd-scroll" key={pane + page}>
            {panels}
            {pane === Pane.Values &&
              (visible.length ? (
                <table>
                  <thead>
                    <tr>
                      {head.map((v) => (
                        <th key={v}>{v}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {slice.map((p, i) => {
                      const [local, utc, value, key, quality] = cells(p);
                      return (
                        <tr
                          key={i}
                          ref={p === selected ? row : undefined}
                          aria-selected={p === selected}
                          onClick={() => pick(p)}
                        >
                          <td>
                            <button title={String(utc)} onClick={() => pick(p)}>
                              {local}
                            </button>
                            {layout === Layout.Side && extra.length > 0 && (
                              <small
                                title={
                                  r.sourceFilter + " · " + key + " · " + l.quality + " · " + quality
                                }
                              >
                                {shortSource(String(key))} · {quality}
                              </small>
                            )}
                          </td>
                          <td>{utc}</td>
                          <td>
                            <b title={String(value)}>{fmt(p.value)}</b>
                          </td>
                          <td title={String(key)}>{shortSource(String(key))}</td>
                          <td>{quality}</td>
                          {aligned.map(({ key, data }) => {
                            const pair = data?.index.get(matchKey(p));
                            return (
                              <td key={key} title={pair?.quality ?? l.noPair}>
                                {pair ? displaySample(key, pair) : "—"}
                              </td>
                            );
                          })}
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              ) : (
                <p>{state}</p>
              ))}
          </div>
        </div>
      </div>
    </>
  );
}
