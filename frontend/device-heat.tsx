import { useMemo, useState, useEffect, useRef, type ReactNode } from "react";
import { ArrowRight, ChevronRight, ChevronLeft, LocateFixed } from "lucide-react";
import {
  HeatPeriod,
  Measure,
  widths,
  hours,
  cellId,
  cellCount,
  heatSources,
  valueOf,
  type Cell,
} from "./device-heat-model";
import { date, fmt, label } from "./device-card-model";
import { useSamples, groupSamples, type Sample, type Batch } from "./device-detail-data";
import { Trace } from "./device-detail-chart";
import { Csv, type WindowRange } from "./device-card-tools";
import { displaySample } from "./device-aligned";
import t from "./device-heat.ru.json";
import l from "./device-detail.ru.json";
import r from "./device-card.ru.json";
import "./device-heat.css";
enum MapView {
  Hours = "hours",
}
const mapParam = "map",
  heatPageBudget = 16,
  pageRows = 25,
  minimumHourDigits = 2,
  exportName = "hour",
  scale = ["#e6f4f2", "#caeae6", "#9bdcd8", "#64c4c2", "#329da7", "#21778f", "#214e79", "#242f60"],
  lightLevels = 4;
export const initialHeat = () =>
  new URL(window.parent.location.href).searchParams.get(mapParam) === MapView.Hours;
const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
const hourText = (h: number) => String(h).padStart(minimumHourDigits, "0");
const dayText = (from: number) =>
  new Date(from).toLocaleDateString("ru", { day: "numeric", month: "short" });
const exact = (p: Sample) =>
  new Date(p.at).toLocaleTimeString("ru", {
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    fractionalSecondDigits: 3,
  });
type Props = {
  id: string;
  metric: string;
  cache: Map<string, Batch>;
  end: number;
  suffix: string;
  panelId: string;
  panelHidden: boolean;
  side: boolean;
  togglePanel: () => void;
  averageAllowed: boolean;
  preferred?: string;
};
const hint = {
  [Measure.Mean]: t.meanHint,
  [Measure.Peak]: t.peakHint,
  [Measure.Count]: t.countHint,
  [Measure.Coverage]: t.dayHint,
};
export function HeatView(props: Props) {
  const [period, choose] = useState(HeatPeriod.Month);
  const [mode, setMode] = useState(props.averageAllowed ? Measure.Mean : Measure.Coverage);
  const [requested, setSource] = useState(props.preferred);
  return (
    <>
      <div className="dc-inline dh-bar">
        <div className="dc-seg">
          {Object.values(HeatPeriod).map((v) => (
            <button key={v} aria-pressed={v === period} onClick={() => choose(v)}>
              {t.periods[v]}
            </button>
          ))}
        </div>
        <b>
          {date(props.end - widths[period])} — {date(props.end)}
        </b>
        <small>{zone}</small>
        <i />
        <div className="dc-seg">
          {Object.values(Measure)
            .filter((v) => props.averageAllowed || v === Measure.Count || v === Measure.Coverage)
            .map((v) => (
              <button key={v} title={hint[v]} aria-pressed={v === mode} onClick={() => setMode(v)}>
                {t.modes[v]}
              </button>
            ))}
        </div>
      </div>
      <Matrix key={period} {...props} {...{ period, mode, requested, setSource }} />
    </>
  );
}
type MatrixProps = Props & {
  period: HeatPeriod;
  mode: Measure;
  requested?: string;
  setSource: (s: string) => void;
};
function Matrix({
  id,
  metric,
  cache,
  end,
  suffix,
  panelId,
  panelHidden,
  side,
  togglePanel,
  period,
  mode,
  requested,
  setSource,
}: MatrixProps) {
  const range = { from: end - widths[period], to: end };
  const { rows, pending, cursor, failed, limited, load } = useSamples(
    id,
    metric,
    range,
    cache,
    JSON.stringify([metric, range]),
    heatPageBudget,
  );
  const sources = useMemo(() => heatSources(rows, end), [rows, end]);
  const source = requested ?? sources[0]?.source;
  useEffect(() => {
    if (!requested && source && !pending && !cursor && !failed) setSource(source);
  }, [requested, source, pending, cursor, failed, setSource]);
  const active = sources.find((s) => s.source === source);
  const [chosen, pick] = useState<number>();
  const [stamp, select] = useState<number>();
  const cells = Array.from(active?.cells.values() ?? []);
  const values = cells.map((c) => valueOf(c, mode));
  const min = Math.min(...values),
    max = Math.max(...values);
  const level = (v: number) =>
    max === min ? lightLevels : Math.round(((scale.length - 1) * (v - min)) / (max - min));
  const best = cells.find((c) => valueOf(c, mode) === max);
  const selected = chosen === undefined ? best : active?.cells.get(chosen);
  const hour =
    selected?.dates.find((d) => d.from === stamp) ??
    (mode === Measure.Peak ? selected?.dates.find((d) => d.peak === selected.peak) : undefined) ??
    selected?.dates[0];
  const missing = rows.filter((p) => !p.sourceId).length;
  const units = mode === Measure.Mean || mode === Measure.Peak ? suffix : "";
  function focus(cell?: Cell) {
    pick(cell?.id);
    select(undefined);
  }
  const hourEnd = hour ? new Date(hour.from).setHours(new Date(hour.from).getHours() + 1) : end;
  const interval = hour && {
    from: Math.max(range.from, hour.from),
    to: Math.min(end, hourEnd),
  };
  const known = active?.cells.size ?? 0;
  return (
    <>
      <div className="dc-inline dd-tools dh-tools">
        <select
          aria-label={t.source}
          title={requested ? source : t.auto}
          value={source ?? ""}
          onChange={(e) => {
            setSource(e.target.value);
            focus();
          }}
        >
          {Array.from(new Set([...(source ? [source] : []), ...sources.map((s) => s.source)])).map(
            (s) => (
              <option value={s} key={s}>
                {s}
              </option>
            ),
          )}
        </select>
        <span>
          {t.coverage}{" "}
          <b>
            {known} / {cellCount}
          </b>
        </span>
        <span>
          {t.repeated} <b>{active?.repeated ?? 0}</b>
        </span>
        {!!missing && (
          <small>
            {t.unknown} · {missing}
          </small>
        )}
        <i />
        {pending && (
          <small role="status">
            {l.loading} {rows.length}
          </small>
        )}
        {failed && <strong role="alert">{limited ? l.limited : l.failed}</strong>}
        {!pending && (cursor || failed) && (
          <button onClick={load}>{failed ? l.retry : l.more}</button>
        )}
        <button disabled={!best} onClick={() => focus(best)}>
          <LocateFixed />
          {t.top}
        </button>
      </div>
      {(cursor || failed) && !!rows.length && <strong className="dd-warning">{t.limited}</strong>}
      {!active || !selected || !hour || !interval ? (
        <div className="dc-empty">
          {pending ? l.loading : failed ? l.failed : requested ? t.noSource : t.noRows}
        </div>
      ) : (
        <div className="dd-body dh-body">
          {side && (
            <button
              className="dd-panel-toggle"
              aria-expanded={!panelHidden}
              aria-controls={panelId}
              aria-label={panelHidden ? l.showPanel : l.hidePanel}
              title={panelHidden ? l.showPanel : l.hidePanel}
              onClick={togglePanel}
            >
              <ArrowRight aria-hidden="true" />
              {panelHidden && <span>{t.raw}</span>}
            </button>
          )}
          <HourChart
            key={JSON.stringify([source, hour.from])}
            dates={selected.dates}
            selectDate={select}
            numeric={mode === Measure.Mean || mode === Measure.Peak}
            {...{ hour, interval, metric, suffix, panelId, panelHidden, side }}
          >
            <div className="dc-inline dh-caption">
              <h3>
                {t.modes[mode]} {units}
              </h3>
              <i />
              <small>{t.none}</small>
              <span className="dh-blank" />
              <small>{t.one}</small>
              <span className="dh-once" />
              <b>{fmt(min)}</b>
              <span className="dh-scale">
                {scale.map((background) => (
                  <span key={background} style={{ background }} />
                ))}
              </span>
              <b>{fmt(max)}</b>
            </div>
            <div
              className="dh-grid"
              style={{ gridTemplateColumns: `auto repeat(${hours.length},minmax(0,1fr))` }}
            >
              <small>{t.hours}</small>
              {hours.map((h) => (
                <small key={h}>{hourText(h)}</small>
              ))}
              {t.days.map((day, i) => (
                <div className="dh-day" key={day}>
                  <b>{day}</b>
                  {hours.map((h) => {
                    const id = cellId(i, h),
                      cell = active.cells.get(id),
                      name = day + " · " + hourText(h) + ":00";
                    if (!cell)
                      return (
                        <span
                          className="dh-blank"
                          key={h}
                          title={name + " · " + t.none}
                          aria-label={name + " · " + t.none}
                        />
                      );
                    const value = valueOf(cell, mode),
                      index = level(value);
                    const text = [
                      name,
                      fmt(value) + " " + units,
                      t.dateCount + " " + cell.dates.length,
                      t.sampleCount + " " + cell.count,
                    ].join(" · ");
                    return (
                      <button
                        key={h}
                        style={{
                          background: scale[index],
                          color: index >= lightLevels ? "white" : "#153254",
                        }}
                        title={text}
                        aria-label={text}
                        aria-pressed={selected.id === id}
                        onClick={() => focus(cell)}
                      >
                        {cell.dates.length === 1 && <span />}
                        {mode === Measure.Coverage && cell.dates.length}
                      </button>
                    );
                  })}
                </div>
              ))}
            </div>
            <small>{!active.repeated && !pending && !cursor ? t.some : hint[mode]}</small>
            {(interval.from !== hour.from || interval.to !== hourEnd) && (
              <small className="dd-warning">{t.partial}</small>
            )}
            <div className="dc-inline dh-hour">
              <h3>
                {t.days[Math.floor(selected.id / hours.length)]} ·{" "}
                {hourText(selected.id % hours.length)}:00
              </h3>
              <b>
                {fmt(valueOf(selected, mode))} {units}
              </b>
              <small>
                {t.dateCount} · {selected.dates.length}　{t.sampleCount} · {selected.count}
              </small>
              <i />
              <div className="dc-seg" aria-label={t.date}>
                {selected.dates.map((d) => (
                  <button
                    key={d.from}
                    aria-pressed={hour.from === d.from}
                    onClick={() => select(d.from)}
                  >
                    {dayText(d.from)}
                  </button>
                ))}
              </div>
            </div>
          </HourChart>
        </div>
      )}
    </>
  );
}

type HourProps = Pick<Props, "metric" | "suffix" | "panelId" | "panelHidden" | "side"> & {
  dates: Cell["dates"];
  selectDate: (from: number) => void;
  numeric: boolean;
  hour: Cell["dates"][number];
  interval: WindowRange;
  children: ReactNode;
};
function HourChart({
  dates,
  selectDate,
  numeric,
  hour,
  interval,
  metric,
  suffix,
  panelId,
  panelHidden,
  side,
  children,
}: HourProps) {
  const [zoom, change] = useState<WindowRange>(),
    [selected, pin] = useState<Sample>(),
    [page, go] = useState(0);
  const range = zoom ?? interval;
  const points = hour.points.filter((p) => p.at >= range.from && p.at < range.to);
  const pages = Math.ceil(points.length / pageRows);
  const row = useRef<HTMLTableRowElement>(null);
  const pick = (p: Sample) => {
    pin(p);
    go(Math.floor(points.indexOf(p) / pageRows));
  };
  function apply(next?: WindowRange) {
    change(next);
    pin(undefined);
    go(0);
  }
  useEffect(() => {
    if (!panelHidden) row.current?.scrollIntoView({ block: "nearest" });
  }, [selected, panelHidden, page, side]);
  const header = [t.time, t.utc, label(metric) + " " + suffix, l.quality, r.sourceFilter];
  return (
    <>
      <div className="dd-main">
        {children}
        {zoom && (
          <div className="dc-inline">
            <button onClick={() => apply()}>{t.back}</button>
            <small>
              {date(range.from)} — {date(range.to)}
            </small>
          </div>
        )}
        {points.length ? (
          <Trace
            range={range}
            groups={groupSamples(points)}
            guides={[]}
            markers={[]}
            work={[]}
            dots
            selected={selected}
            pick={pick}
            zoom={apply}
            suffix={suffix}
          />
        ) : (
          <div className="dc-empty">{l.noValues}</div>
        )}
      </div>
      <div
        id={panelId}
        className="dd-details dh-panel"
        aria-hidden={panelHidden}
        inert={panelHidden}
      >
        <div className="dd-tabs">
          <strong>
            {date(hour.from)} · {label(metric)} {suffix}
          </strong>
        </div>
        {side && dates.length > 1 && (
          <div className="dh-dates">
            <table>
              <thead>
                <tr>
                  <th>{t.date}</th>
                  <th>{t.sampleCount}</th>
                  {numeric && (
                    <>
                      <th>
                        {t.modes.mean} {suffix}
                      </th>
                      <th>
                        {t.modes.peak} {suffix}
                      </th>
                    </>
                  )}
                </tr>
              </thead>
              <tbody>
                {dates.map((d) => (
                  <tr
                    key={d.from}
                    aria-selected={d.from === hour.from}
                    onClick={() => selectDate(d.from)}
                  >
                    <td>
                      <button onClick={() => selectDate(d.from)}>{dayText(d.from)}</button>
                    </td>
                    <td>{d.points.length}</td>
                    {numeric && (
                      <>
                        <td>{fmt(d.mean)}</td>
                        <td>{fmt(d.peak)}</td>
                      </>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div className="dc-inline dd-page">
          <small>
            {t.sampleCount} · {points.length}
          </small>
          <i />
          {pages > 1 && (
            <>
              <button aria-label={l.prev} disabled={!page} onClick={() => go(page - 1)}>
                <ChevronLeft />
              </button>
              {page + 1} / {pages}
              <button aria-label={l.next} disabled={page + 1 >= pages} onClick={() => go(page + 1)}>
                <ChevronRight />
              </button>
            </>
          )}
          <Csv
            head={header}
            rows={points.map((p) => [
              new Date(p.at).toLocaleDateString("ru") + " " + exact(p),
              p.timestamp,
              p.value,
              p.quality,
              p.sourceId,
            ])}
            name={exportName}
          />
        </div>
        <div className="dd-scroll" key={page}>
          <table>
            <thead>
              <tr>
                <th>{t.time}</th>
                <th>
                  {t.reading} {suffix}
                </th>
                <th>{l.quality}</th>
              </tr>
            </thead>
            <tbody>
              {points.slice(page * pageRows, (page + 1) * pageRows).map((p, i) => (
                <tr
                  key={i}
                  ref={p === selected ? row : undefined}
                  aria-selected={p === selected}
                  onClick={() => pick(p)}
                >
                  <td>
                    <button title={p.timestamp} onClick={() => pick(p)}>
                      {exact(p)}
                    </button>
                  </td>
                  <td title={String(p.value)}>{displaySample(metric, p)}</td>
                  <td>{p.quality ?? l.unknown}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </>
  );
}
