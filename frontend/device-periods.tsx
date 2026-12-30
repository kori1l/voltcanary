import { useState, useMemo, useRef, useEffect, type ReactNode } from "react";
import { z } from "zod";
import { Trace, colors } from "./device-detail-chart";
import { groupSamples, useSamples, type Sample, type Batch } from "./device-detail-data";
import { Span, durations, fmt, date, label } from "./device-card-model";
import { minuteMs } from "./devices-review-model";
import { Csv, type WindowRange } from "./device-card-tools";
import { doorsMetric, displaySample } from "./device-aligned";
import r from "./device-card.ru.json";
import l from "./device-detail.ru.json";
import t from "./device-periods.ru.json";
import "./device-periods.css";
export enum Offset {
  Off = "off",
  Previous = "previous",
  Day = "day",
  Week = "week",
}
const offsetParam = "offset",
  rowsPerPage = 25,
  exportName = "periods";
export function initialOffset() {
  return z
    .nativeEnum(Offset)
    .catch(Offset.Off)
    .parse(new URL(window.parent.location.href).searchParams.get(offsetParam));
}
export function offsetMs(mode: Offset, range: WindowRange, locked?: number) {
  const width = range.to - range.from;
  switch (mode) {
    case Offset.Off:
      return 0;
    case Offset.Previous:
      return locked ?? width;
    case Offset.Day:
      return durations[Span.Day];
    case Offset.Week:
      return durations[Span.Week];
  }
}
type Feed = ReturnType<typeof useSamples>;
type Props = {
  id: string;
  metric: string;
  range: WindowRange;
  source?: string;
  cache: Map<string, Batch>;
  comparison: Offset;
  shift: number;
  setOffset: (v: Offset) => void;
  averageAllowed: boolean;
  panelControl: ReactNode;
  panelId: string;
  panelHidden: boolean;
  current: Feed;
  zoom: (v: WindowRange) => void;
  suffix: string;
  chooseSource: (v: string) => void;
};
const exact = (p: Sample) =>
  new Date(p.timestamp).toLocaleString("ru", {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    fractionalSecondDigits: 3,
  });
function summarize(rows: Sample[], source: string, range: WindowRange, delta: number) {
  const points = rows
    .filter((p) => p.sourceId === source && p.at >= range.from && p.at < range.to)
    .map((p) => ({ ...p, at: p.at + delta }));
  const group = groupSamples(points)[0] ?? { points, source, limit: 0, gaps: 0 };
  const peak = points.reduce<Sample | undefined>(
    (a, b) => (!a || b.value > a.value ? b : a),
    undefined,
  );
  const mean = points.length
    ? points.reduce((sum, p) => sum + p.value, 0) / points.length
    : undefined;
  const delay = points.length
    ? Math.floor((points[0].at - delta - range.from) / minuteMs)
    : undefined;
  return { group, points, peak, mean, delay };
}
function Status({ feed, name }: { feed: Feed; name: string }) {
  if (feed.pending)
    return (
      <small>
        {name} · {l.loading}
      </small>
    );
  if (!feed.failed && !feed.cursor) return null;
  return (
    <button
      onClick={feed.load}
      title={feed.limited ? l.limited : feed.failed ? l.failed : l.partial}
    >
      {name} · {feed.failed ? l.retry : l.more}
    </button>
  );
}
export function Periods({
  id,
  metric,
  range,
  source,
  cache,
  comparison,
  shift,
  setOffset,
  averageAllowed,
  panelControl,
  panelId,
  panelHidden,
  current,
  zoom,
  suffix,
  chooseSource,
}: Props) {
  const prior = { from: range.from - shift, to: range.to - shift };
  const before = useSamples(id, metric, prior, cache, JSON.stringify([metric, prior]));
  const sources = useMemo(
    () =>
      groupSamples(current.rows)
        .filter((g) => g.source)
        .sort((a, b) => b.points.length - a.points.length)
        .map((g) => g.source),
    [current.rows],
  );
  const key = source || sources[0];
  const [dots, setDots] = useState(false);
  const width = range.to - range.from;
  return (
    <>
      <div className="dc-inline dd-tools">
        <select
          value={key ?? ""}
          aria-label={t.source}
          title={key || t.fromSource}
          onChange={(e) => chooseSource(e.target.value)}
        >
          {Array.from(new Set([...(key ? [key] : []), ...sources])).map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
        <div className="dc-seg" aria-label={t.compareLabel}>
          {[Offset.Previous, Offset.Day, Offset.Week].map((v) => (
            <button
              key={v}
              disabled={offsetMs(v, range) < width}
              aria-pressed={comparison === v}
              onClick={() => setOffset(v)}
            >
              {v === Offset.Previous ? t.previous : v === Offset.Day ? t.day : t.week}
            </button>
          ))}
        </div>
        <label>
          <input type="checkbox" checked={dots} onChange={() => setDots(!dots)} />
          {l.points}
        </label>
        {comparison === Offset.Previous && shift !== width && <small>{t.previousZoom}</small>}
        <i />
        <Status name={t.main} feed={current} />
        <Status name={t.before} feed={before} />
      </div>
      {key ? (
        <Overlay
          key={key}
          {...{
            metric,
            range,
            prior,
            current,
            before,
            panelControl,
            panelId,
            panelHidden,
            suffix,
            averageAllowed,
            shift,
            dots,
          }}
          zoom={(next) => {
            chooseSource(key);
            zoom(next);
          }}
          source={key}
          automatic={!source && sources.length > 1}
        />
      ) : (
        <p>
          {current.pending
            ? l.loading
            : current.failed
              ? current.limited
                ? l.limited
                : l.failed
              : current.rows.length
                ? t.missing
                : t.emptyBoth}
        </p>
      )}
    </>
  );
}
type OverlayProps = Pick<
  Props,
  | "metric"
  | "range"
  | "current"
  | "panelControl"
  | "panelId"
  | "panelHidden"
  | "suffix"
  | "zoom"
  | "averageAllowed"
  | "shift"
> & { source: string; prior: WindowRange; before: Feed; dots: boolean; automatic: boolean };
function Overlay({
  metric,
  source,
  range,
  prior,
  current,
  before,
  panelControl,
  panelId,
  panelHidden,
  suffix,
  zoom,
  averageAllowed,
  shift,
  dots,
  automatic,
}: OverlayProps) {
  const main = useMemo(
    () => summarize(current.rows, source, range, 0),
    [current.rows, source, range.from, range.to],
  );
  const past = useMemo(
    () => summarize(before.rows, source, prior, shift),
    [before.rows, source, prior.from, prior.to, shift],
  );
  const periods = [main, past];
  const [older, showOlder] = useState(false),
    [page, go] = useState(0),
    [selected, pin] = useState<Sample>();
  const row = useRef<HTMLTableRowElement>(null);
  useEffect(() => {
    if (!panelHidden) row.current?.scrollIntoView({ block: "nearest" });
  }, [selected, panelHidden, page]);
  const pick = (p: Sample) => {
    const old = past.points.includes(p);
    showOlder(old);
    pin(p);
    go(Math.floor((old ? past : main).points.indexOf(p) / rowsPerPage));
  };
  const partial = !!(
    current.cursor ||
    before.cursor ||
    current.failed ||
    before.failed ||
    current.pending ||
    before.pending
  );
  const rows = older ? past.points : main.points;
  const pages = Math.ceil(rows.length / rowsPerPage);
  const present = (v?: number) => (v === undefined ? "—" : fmt(v));
  const stat = (title: string, a?: number, b?: number) => {
    const delta = partial || a === undefined || b === undefined ? undefined : a - b;
    return (
      <tr>
        <td>{title}</td>
        <td>{present(a)}</td>
        <td>{present(b)}</td>
        <td title={t.deltaHint}>
          {delta && delta > 0 ? "+" : ""}
          {present(delta)}
        </td>
      </tr>
    );
  };
  const header = [t.time, l.utc, label(metric) + " " + suffix, l.quality, r.sourceFilter];
  const cells = (p: Sample) => [exact(p), p.timestamp, p.value, p.quality ?? l.unknown, source];
  return (
    <div className="dd-body dp-body">
      {panelControl}
      <div className="dd-main">
        <div className="dc-inline dp-legend">
          {[range, prior].map((v, i) => (
            <b key={v.from} style={{ color: colors[i] }}>
              {i ? t.before : t.main} · {date(v.from)} — {date(v.to)}
            </b>
          ))}
        </div>
        <small>{t.hint}</small>
        {automatic && <small>{t.auto}</small>}
        {partial ? (
          <strong className="dd-warning">
            {before.limited || current.limited
              ? l.limited
              : before.failed || current.failed
                ? l.failed
                : t.partial}
          </strong>
        ) : !main.points.length ? (
          <strong className="dd-warning">{t.noPrimary}</strong>
        ) : !past.points.length ? (
          <strong className="dd-warning">{t.empty}</strong>
        ) : (
          <>
            {periods.map((p, i) =>
              p.delay && p.delay * minuteMs > p.group.limit ? (
                <small className="dp-note" key={i}>
                  {i ? t.before : t.main} · {t.late} · {p.delay} {t.minutes}
                </small>
              ) : null,
            )}
            {main.points.length !== past.points.length && (
              <small className="dp-note">{t.different}</small>
            )}
          </>
        )}
        {main.points.length || past.points.length ? (
          <Trace
            groups={periods.map((p) => p.group)}
            comparison={{ offset: shift, binary: metric === doorsMetric }}
            range={range}
            guides={[]}
            work={[]}
            markers={[]}
            dots={dots}
            selected={selected}
            pick={pick}
            zoom={zoom}
            suffix={suffix}
          />
        ) : (
          <div className="dc-empty">{t.emptyBoth}</div>
        )}
        <div className="dc-inline">
          {periods.map((p, i) => (
            <button key={i} disabled={!p.peak} onClick={() => p.peak && pick(p.peak)}>
              {i ? t.beforePeak : t.mainPeak} · {present(p.peak?.value)} {suffix}
            </button>
          ))}
        </div>
      </div>
      <div
        id={panelId}
        inert={panelHidden}
        aria-hidden={panelHidden}
        className="dd-details dp-panel"
      >
        <div className="dd-tabs">
          <strong>
            {t.summary} · {label(metric)} {suffix}
          </strong>
        </div>
        <div className="dp-content">
          <table>
            <thead>
              <tr>
                {[t.window, t.main, t.before, t.difference].map((v) => (
                  <th key={v}>{v}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {averageAllowed && stat(t.mean, main.mean, past.mean)}
              {stat(t.peak, main.peak?.value, past.peak?.value)}
              {stat(r.points, main.points.length || undefined, past.points.length || undefined)}
              {(!!main.delay || !!past.delay) && stat(t.delay, main.delay, past.delay)}
              {[t.from, t.to].map((name, i) => (
                <tr key={name}>
                  <td>{name}</td>
                  {periods.map(({ points }, j) => {
                    const p = points[i ? points.length - 1 : 0];
                    return (
                      <td key={j} title={p && exact(p)}>
                        {p ? new Date(p.timestamp).toLocaleTimeString("ru") : "—"}
                      </td>
                    );
                  })}
                  <td />
                </tr>
              ))}
            </tbody>
          </table>
          <small>{t.deltaHint}</small>
        </div>
        <div className="dp-records">
          <div className="dc-inline dd-page">
            <div className="dc-seg">
              {[false, true].map((old) => (
                <button
                  key={String(old)}
                  aria-pressed={old === older}
                  onClick={() => {
                    showOlder(old);
                    go(0);
                    pin(undefined);
                  }}
                >
                  {old ? t.before : t.main}
                </button>
              ))}
            </div>
            <i />
            {pages > 0 && (
              <>
                <button aria-label={l.prev} disabled={!page} onClick={() => go(page - 1)}>
                  ‹
                </button>
                {page + 1} / {pages}
                <button
                  aria-label={l.next}
                  disabled={page + 1 >= pages}
                  onClick={() => go(page + 1)}
                >
                  ›
                </button>
              </>
            )}
            <Csv head={header} rows={rows.map(cells)} name={exportName} />
          </div>
          <div className="dd-scroll" key={JSON.stringify([older, page])}>
            {rows.length ? (
              <table>
                <thead>
                  <tr>
                    <th>{t.time}</th>
                    <th>
                      {label(metric)} {suffix}
                    </th>
                    <th>{l.quality}</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.slice(page * rowsPerPage, (page + 1) * rowsPerPage).map((p, i) => (
                    <tr
                      key={i}
                      ref={selected === p ? row : undefined}
                      aria-selected={selected === p}
                      onClick={() => pick(p)}
                    >
                      <td>
                        <button title={p.timestamp} onClick={() => pick(p)}>
                          {exact(p)}
                        </button>
                      </td>
                      <td>{displaySample(metric, p)}</td>
                      <td>{p.quality ?? l.unknown}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : (
              <p>{partial ? t.unknown : l.noValues}</p>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
