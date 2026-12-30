import { CompareChart, CompareActions } from "./device-compare";
import { createPortal } from "react-dom";
import { Detail, initialLayout, Layout } from "./device-detail";
import { initialSignals } from "./device-aligned";
import type { Snapshot } from "./device-card-model";
import { Maximize2, Minimize2 } from "lucide-react";
import type { BaselineResponse } from "./src/analytics/analyticsApi";
import { TimeTools, type WindowRange } from "./device-card-tools";
import t from "./device-card-tabs.ru.json";
import { useState, useEffect, useMemo, useRef } from "react";
import { Link } from "react-router-dom";
import { ArrowUpRight, History } from "lucide-react";
import { getTelemetryEnvelope, type TelemetryChart } from "./src/telemetry/telemetryApi";
import { type AlertResponse } from "./src/alerts/alertsApi";
import { Anchor, Span, durations, date, fmt, label, unit, critical } from "./device-card-model";
import { Tab, dayMs, stamp } from "./devices-review-model";
import r from "./device-card.ru.json";
const defaultWidthPx = 920,
  defaultHeightPx = 264,
  left = 74,
  right = 20,
  top = 18,
  bottom = 34,
  ticks = 4,
  paddingShare = 0.12,
  defaultRange = 1,
  labelOffset = 10,
  hoverRadius = 5,
  dotRadius = 2.4;
const fractions = Array.from({ length: ticks + 1 }, (_, i) => i / ticks);
type Point = { timestamp: string; value: number };
function chartSeries(chart: TelemetryChart) {
  const buckets = chart.buckets ?? [];
  const points: Point[] = chart.points?.length
    ? chart.points
    : buckets.flatMap((b) =>
        b.count
          ? [
              { timestamp: b.firstAt, value: b.firstValue },
              { timestamp: b.minAt, value: b.min },
              { timestamp: b.maxAt, value: b.max },
              { timestamp: b.lastAt, value: b.lastValue },
            ]
          : [],
      );
  return points
    .filter((p) => Number.isFinite(p.value) && Number.isFinite(Date.parse(p.timestamp)))
    .slice()
    .sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp));
}
type SeriesProps = {
  plot: PlotProps;
  baseline?: BaselineResponse;
  focusAt?: number;
  enlarged?: boolean;
  data: TelemetryChart;
  detailed?: boolean;
  metric: string;
  from: number;
  to: number;
  events: AlertResponse[];
  inspect: (a: AlertResponse) => void;
};
function Zoom({ series, close }: { series: SeriesProps; close: () => void }) {
  const [layout, choose] = useState(
    () => initialLayout() ?? (initialSignals(series.plot).length ? Layout.Side : Layout.Bottom),
  );
  const modal = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const el = modal.current!;
    el.showModal();
    return () => el.close();
  }, []);
  return createPortal(
    <dialog
      ref={modal}
      aria-label={t.enlarge}
      className="dc dc-zoom"
      onCancel={close}
      onClick={(e) => {
        if (e.target === e.currentTarget) close();
      }}
    >
      {layout !== Layout.Original ? (
        <Detail plot={series.plot} layout={layout} choose={choose} close={close} />
      ) : (
        <section>
          <div className="dc-inline">
            <h2>
              {label(series.metric)} {unit(series.metric) || series.data.unit}
            </h2>
            <small>
              {date(series.from)} — {date(series.to)}
            </small>
            <i />
            <button onClick={() => choose(Layout.Bottom)}>{t.detailReview}</button>
            <button onClick={close} aria-label={t.collapse}>
              <Minimize2 />
              {t.collapse}
            </button>
          </div>
          <Series
            {...series}
            enlarged
            inspect={(a) => {
              close();
              series.inspect(a);
            }}
          />
        </section>
      )}
    </dialog>,
    document.body,
  );
}
function Series(props: SeriesProps) {
  const { data, detailed, metric, from, to, events, inspect, baseline, focusAt, enlarged } = props;
  const [zoom, setZoom] = useState(!!props.plot.autoOpen && !enlarged);
  const reference = baseline?.metric === metric && baseline.sampleCount > 0 ? baseline : undefined;
  const points = useMemo(() => chartSeries(data), [data]);
  const svg = useRef<SVGSVGElement>(null);
  const [{ width, height }, resize] = useState({ width: defaultWidthPx, height: defaultHeightPx });
  useEffect(() => {
    if (!svg.current) return;
    const observer = new ResizeObserver(([entry]) => {
      const { width, height } = entry.contentRect;
      if (width > left + right && height > top + bottom) resize({ width, height });
    });
    observer.observe(svg.current);
    return () => observer.disconnect();
  }, [points.length]);
  const plotWidth = width - left - right,
    plotHeight = height - top - bottom;
  const [cursor, setCursor] = useState<number>();
  if (!points.length) return <div className="dc-empty">{r.noData}</div>;
  const min = data.summary?.min ?? Math.min(...points.map((p) => p.value)),
    max = data.summary?.max ?? Math.max(...points.map((p) => p.value));
  const lastValue = data.summary?.lastValue ?? points[points.length - 1].value;
  const pad = (max - min || Math.abs(max) || defaultRange) * paddingShare;
  const low = Math.min(min, reference?.mean ?? min, reference?.p90 ?? min) - pad,
    high = Math.max(max, reference?.mean ?? max, reference?.p90 ?? max) + pad;
  const axisDigits = Math.max(0, 1 - Math.floor(Math.log10((high - low) / ticks)));
  const maxAxisPrecision = 6;
  const axis = new Intl.NumberFormat("ru", {
    maximumFractionDigits: Math.min(maxAxisPrecision, axisDigits),
  });
  const x = (at: number) => left + (plotWidth * (at - from)) / (to - from),
    y = (v: number) => top + (plotHeight * (high - v)) / (high - low);
  const suffix = unit(metric) || data.unit || "";
  const nearest =
    cursor === undefined
      ? undefined
      : points.reduce((prev, p) =>
          Math.abs(Date.parse(p.timestamp) - cursor) < Math.abs(Date.parse(prev.timestamp) - cursor)
            ? p
            : prev,
        );
  const time = (t: number) =>
    to - from >= dayMs
      ? stamp(t)
      : new Date(t).toLocaleTimeString("ru", { hour: "2-digit", minute: "2-digit" });
  const gapLimit = (to - from) / ticks / ticks;
  const line = points
    .map((p, i) => {
      const delta = i ? Date.parse(p.timestamp) - Date.parse(points[i - 1].timestamp) : Infinity;
      return (
        (delta > gapLimit || delta <= 0 || data.summary?.gapCount ? "M" : "L") +
        x(Date.parse(p.timestamp)) +
        "," +
        y(p.value)
      );
    })
    .join(" ");
  return (
    <div className="dc-series">
      {zoom && (
        <Zoom
          series={props}
          close={() => {
            setZoom(false);
            props.plot.dismiss?.();
          }}
        />
      )}
      {!enlarged && (
        <button
          className="dc-enlarge"
          aria-label={t.enlarge + " · " + label(metric)}
          title={t.enlarge}
          onClick={() => setZoom(true)}
        >
          <Maximize2 />
        </button>
      )}
      {reference && (
        <div className="dc-inline dc-key">
          <span>
            {t.mean} · {fmt(reference.mean)} {suffix}
          </span>
          <span>
            {t.p90} · {fmt(reference.p90)} {suffix}
          </span>
        </div>
      )}
      <svg
        ref={svg}
        onClick={enlarged ? undefined : () => setZoom(true)}
        role="img"
        aria-label={label(metric)}
        viewBox={`0 0 ${width} ${height}`}
        preserveAspectRatio="none"
        onPointerLeave={() => setCursor(undefined)}
        onPointerMove={(e) => {
          const box = e.currentTarget.getBoundingClientRect();
          setCursor(
            from +
              ((to - from) * (((e.clientX - box.left) * width) / box.width - left)) / plotWidth,
          );
        }}
      >
        <title>{enlarged ? label(metric) : t.zoomHint}</title>
        {fractions.map((f) => (
          <g key={f}>
            <line
              x1={left}
              x2={width - right}
              y1={top + plotHeight * f}
              y2={top + plotHeight * f}
              stroke="#e2e8f2"
            />
            <text
              textAnchor="end"
              x={left - labelOffset}
              y={top + plotHeight * f}
              dominantBaseline="middle"
            >
              {axis.format(high - (high - low) * f)}
            </text>
            <text
              x={left + f * plotWidth}
              y={height - labelOffset}
              textAnchor={f === 0 ? "start" : f === 1 ? "end" : "middle"}
            >
              {time(from + f * (to - from))}
            </text>
          </g>
        ))}
        {reference && (
          <>
            <line
              x1={left}
              x2={width - right}
              y1={y(reference.mean)}
              y2={y(reference.mean)}
              stroke="#158477"
              strokeWidth="2"
              strokeDasharray="8 5"
            />
            <line
              x1={left}
              x2={width - right}
              y1={y(reference.p90)}
              y2={y(reference.p90)}
              stroke="#9958bd"
              strokeWidth="2"
              strokeDasharray="3 5"
            />
          </>
        )}
        {focusAt !== undefined && focusAt >= from && focusAt < to && (
          <g>
            <title>
              {t.detection} · {date(focusAt)}
            </title>
            <line
              x1={x(focusAt)}
              x2={x(focusAt)}
              y1={top}
              y2={height - bottom}
              stroke="#c35e11"
              strokeWidth="2"
            />
            <circle cx={x(focusAt)} cy={top} r={hoverRadius} fill="#c35e11" />
          </g>
        )}
        <path
          d={line}
          stroke="#5559d6"
          vectorEffect="non-scaling-stroke"
          strokeWidth="2"
          fill="none"
        />
        {points.map((p, i) => (
          <circle
            key={i}
            cx={x(Date.parse(p.timestamp))}
            cy={y(p.value)}
            r={dotRadius}
            fill="#5559d6"
          />
        ))}
        {events.map((a) => (
          <g
            key={a.id}
            onClick={(e) => {
              e.stopPropagation();
              inspect(a);
            }}
            className="dc-marker"
            transform={`translate(${x(Date.parse(a.createdAt))},0)`}
          >
            <title>
              {a.title} · {date(a.createdAt)}
            </title>
            <line
              y1={top}
              y2={height - bottom}
              stroke={critical(a) ? "#bc3648" : "#ba7617"}
              strokeDasharray="5 4"
            />
            <circle cy={top} r="6" fill={critical(a) ? "#bc3648" : "#ba7617"} />
          </g>
        ))}
        {nearest && (
          <g pointerEvents="none">
            <line
              x1={x(Date.parse(nearest.timestamp))}
              x2={x(Date.parse(nearest.timestamp))}
              y1={top}
              y2={height - bottom}
              stroke="#74839d"
            />
            <circle
              cx={x(Date.parse(nearest.timestamp))}
              cy={y(nearest.value)}
              r={hoverRadius}
              fill="#272991"
            />
          </g>
        )}
      </svg>
      <div className="dc-inline dc-stats">
        <span>
          {nearest ? stamp(nearest.timestamp) : r.lastPeriod}{" "}
          <b>
            {fmt(nearest?.value ?? lastValue)} {suffix}
          </b>
        </span>
        <span>
          {r.min}{" "}
          <b>
            {fmt(min)} {suffix}
          </b>
        </span>
        <span>
          {r.max}{" "}
          <b>
            {fmt(max)} {suffix}
          </b>
        </span>
        {detailed && data.summary && (
          <>
            {data.summary.average != null && (
              <span>
                {r.average}{" "}
                <b>
                  {fmt(data.summary.average)} {suffix}
                </b>
              </span>
            )}
            <span>
              {r.points} <b>{data.summary.count}</b>
            </span>
            <span>
              {r.gaps} <b>{data.summary.gapCount}</b>
            </span>
          </>
        )}
      </div>
    </div>
  );
}
export interface PlotProps {
  snapshot: Snapshot;
  wireUnit?: string;
  autoOpen?: boolean;
  dismiss?: () => void;
  baseline?: BaselineResponse;
  focusAt?: number;
  detailed?: boolean;
  onExpand?: () => void;
  comparison?: string;
  id: string;
  metric: string;
  choices: string[];
  from: number;
  to: number;
  span: Span;
  anchor: Anchor;
  events: AlertResponse[];
  canArchive: boolean;
  setMetric: (key: string) => void;
  setSpan: (s: Span) => void;
  setRange: (v: WindowRange) => void;
  setAnchor: (a: Anchor) => void;
  inspect: (a: AlertResponse) => void;
}
function Readings(props: PlotProps) {
  const { id, metric, from, to, events, inspect } = props;
  const [data, setData] = useState<TelemetryChart | null>();
  useEffect(() => {
    const ctrl = new AbortController();
    getTelemetryEnvelope(
      id,
      metric,
      new Date(from).toISOString(),
      new Date(to).toISOString(),
      ctrl.signal,
    )
      .then((res) => {
        if (!ctrl.signal.aborted) setData(res);
      })
      .catch(() => {
        if (!ctrl.signal.aborted) setData(null);
      });
    return () => ctrl.abort();
  }, [id, metric, from, to]);
  return data ? (
    <Series
      plot={{ ...props, wireUnit: data.unit }}
      baseline={props.baseline}
      focusAt={props.focusAt}
      detailed={props.detailed}
      {...{ data, metric, from, to, events, inspect }}
    />
  ) : (
    <div className="dc-empty">{data === null ? r.noChart : r.loadingChart}</div>
  );
}
export function Plot(props: PlotProps) {
  const [autoOpen, open] = useState(() => !!initialLayout() && !!props.detailed);
  const dismiss = () => {
    open(false);
    const parent = window.parent;
    const url = new URL(parent.location.href);
    url.searchParams.delete("detail");
    url.searchParams.delete("signal");
    url.searchParams.delete("compare");
    url.searchParams.delete("offset");
    url.searchParams.delete("map");
    parent.history.replaceState(null, "", url);
  };
  const [markers, toggle] = useState(true);
  const visibleEvents = markers ? props.events : [];
  const { metric, choices, from, to, span, anchor, setMetric, setSpan, setAnchor, canArchive } =
    props;
  const query = new URLSearchParams({
    tab: Tab.Telemetry,
    metric,
    from: new Date(from).toISOString(),
    to: new Date(to).toISOString(),
  });
  return (
    <section className="dc-panel dc-plot">
      <div className="dc-inline">
        <select aria-label={r.metric} value={metric} onChange={(e) => setMetric(e.target.value)}>
          {choices.map((k) => (
            <option key={k} value={k}>
              {label(k)} {unit(k)}
            </option>
          ))}
        </select>
        <i />
        {props.detailed && (
          <>
            <CompareChart
              device={props.snapshot.device}
              metric={metric}
              choices={choices}
              range={{ from, to }}
            />
            <CompareActions selection={[props.snapshot.device]} single />
            <button aria-pressed={markers} onClick={() => toggle(!markers)}>
              {t.hideEvents} · {props.events.length}
            </button>
            <TimeTools from={from} to={to} apply={props.setRange} />
          </>
        )}
        <div className="dc-seg">
          {Object.values(Span).map((v) => (
            <button
              key={v}
              aria-pressed={anchor === Anchor.Custom ? durations[v] === to - from : v === span}
              onClick={() => setSpan(v)}
            >
              {r.periods[v]}
            </button>
          ))}
        </div>
      </div>
      <div className="dc-inline dc-period">
        <b>
          {anchor === Anchor.Now
            ? r.now
            : anchor === Anchor.Event
              ? r.eventPeriod
              : anchor === Anchor.Custom
                ? t.absolute
                : r.history}
        </b>
        <span>
          {props.detailed ? date(from) : stamp(from)} — {props.detailed ? date(to) : stamp(to)}
        </span>
        <i />
        <button
          onClick={() => setAnchor(anchor === Anchor.Now ? Anchor.Last : Anchor.Now)}
          disabled={!canArchive && anchor === Anchor.Now}
        >
          <History />
          {anchor === Anchor.Now ? r.archive : r.backNow}
        </button>
      </div>
      {metric ? (
        <Readings
          key={JSON.stringify([metric, from, to])}
          {...props}
          autoOpen={autoOpen}
          dismiss={dismiss}
          events={visibleEvents}
        />
      ) : (
        <div className="dc-empty">{r.noMetric}</div>
      )}
      {props.comparison && (
        <>
          <h3>
            {label(props.comparison)} · {unit(props.comparison)}
          </h3>
          <Readings
            key={JSON.stringify([props.comparison, from, to])}
            {...props}
            events={visibleEvents}
            metric={props.comparison}
          />
        </>
      )}
      <div className="dc-inline dc-foot">
        <small title={r.chartHint}>{r.combined}</small>
        <i />
        {props.onExpand ? (
          <button onClick={props.onExpand}>
            {r.openChart}
            <ArrowUpRight />
          </button>
        ) : (
          <Link title={r.openTools} to={metric ? "?" + query : "?tab=" + Tab.Telemetry}>
            {r.nativeTelemetry}
            <ArrowUpRight />
          </Link>
        )}
      </div>
    </section>
  );
}
