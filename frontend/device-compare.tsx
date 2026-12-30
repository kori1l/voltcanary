import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import detail from "./device-detail.ru.json";
import type { Batch } from "./device-detail-data";
import { canAverage, doorsMetric } from "./device-aligned";
import {
  createContext,
  useMemo,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { z } from "zod";
import { ChartNoAxesCombined, Layers, Plus, Check, X, Search, Undo2 } from "lucide-react";
import { listDevices, type Device } from "./src/devices/devicesApi";
import { getLatestTelemetry } from "./src/telemetry/telemetryApi";
import { typeName, pages, pageSize } from "./devices-review-model";
import { date, preferred, durations, fmt, label, Span, unit } from "./device-card-model";
import { TimeTools, type WindowRange } from "./device-card-tools";
import { groupSamples, useSamples, type Sample } from "./device-detail-data";
import { colors, Trace, clock } from "./device-detail-chart";
import t from "./device-compare.ru.json";
import "./device-compare.css";

enum Entry {
  Chart = "chart",
  List = "list",
  Collection = "collection",
  All = "all",
}
const entry = z
  .nativeEnum(Entry)
  .catch(Entry.All)
  .parse(new URL(window.parent.location.href).searchParams.get("entry"));
const collection = entry === Entry.All || entry === Entry.Collection;
const capacity = colors.length;
type Target = Pick<Device, "name" | "id" | "type">;
type Frame = { metric: string; choices: string[]; range: WindowRange; source?: string };
type Request = { items: Target[]; frame?: Frame };
type Cache = { catalog?: Device[]; samples: Map<string, Batch> };
const failure = (e: unknown) =>
  e instanceof ApiError && e.status === HttpStatus.TOO_MANY_REQUESTS ? detail.limited : t.failed;
const Context = createContext<{
  items: Target[];
  cache: Cache;
  frame?: Frame;
  store: (items: Target[], frame?: Frame) => void;
  open: (req: Request) => void;
} | null>(null);
const contains = (items: Target[], d: Target) => items.some((x) => x.id === d.id);
function merge(items: Target[], more: Target[]) {
  return [...items, ...more.filter((d) => !contains(items, d))];
}
export function CompareHost({ children }: { children: ReactNode }) {
  const [cache] = useState<Cache>(() => ({ samples: new Map() }));
  const [{ items, frame }, save] = useState<Request>({ items: [] }),
    [request, open] = useState<Request>();
  return (
    <Context.Provider
      value={{ items, frame, cache, store: (items, frame) => save({ items, frame }), open }}
    >
      {children}
      {request && <Workspace request={request} close={() => open(undefined)} />}
    </Context.Provider>
  );
}
export function CompareChart({ device, ...frame }: Frame & { device: Target }) {
  const ctx = useContext(Context);
  if (!ctx || (entry !== Entry.All && entry !== Entry.Chart)) return null;
  return (
    <button onClick={() => ctx.open({ items: [device], frame })}>
      <ChartNoAxesCombined />
      {t.title}
    </button>
  );
}
export function CompareActions({
  selection = [],
  single = false,
}: {
  selection?: Target[];
  single?: boolean;
}) {
  const ctx = useContext(Context);
  if (!ctx) return null;
  const { items, store, open } = ctx;
  const next = merge(items, selection);
  const included = selection.every((d) => contains(items, d));
  const limit = t.limit + " " + capacity;
  return (
    <>
      {!single && selection.length > 0 && (entry === Entry.List || entry === Entry.All) && (
        <button
          disabled={selection.length > capacity}
          title={selection.length > capacity ? limit : t.title}
          onClick={() => open({ items: selection })}
        >
          <ChartNoAxesCombined />
          {t.title}
        </button>
      )}
      {collection &&
        (selection.length ? (
          <button
            title={next.length > capacity ? limit : t.saveHint}
            disabled={next.length > capacity}
            aria-pressed={included}
            onClick={() => store(included ? items.filter((d) => !contains(selection, d)) : next)}
          >
            {included ? <Check /> : <Plus />}
            {included ? t.added : t.add}
          </button>
        ) : (
          <button title={t.saveHint} onClick={() => open({ items, frame: ctx.frame })}>
            <Layers />
            {t.group} · {items.length}
          </button>
        ))}
    </>
  );
}
function Workspace({ request, close }: { request: Request; close: () => void }) {
  const ctx = useContext(Context)!;
  const [current, setCurrent] = useState<Frame>();
  const [catalogError, fail] = useState(t.failed);
  const modal = useRef<HTMLDialogElement>(null);
  const [items, set] = useState(request.items),
    [query, search] = useState(""),
    [same, filter] = useState(!!items.length);
  const [catalog, load] = useState<Device[] | null | undefined>(ctx.cache.catalog),
    [retry, reload] = useState(0);
  const primary = items[0];
  const original = primary && primary.id === request.items[0]?.id ? request.frame : undefined;
  const [fallback, update] = useState<{ id: string; frame?: Frame; error?: string }>();
  const frame = original ?? (primary && fallback?.id === primary.id ? fallback.frame : undefined);
  useEffect(() => {
    const el = modal.current!;
    el.showModal();
    return () => el.close();
  }, []);
  useEffect(() => {
    const ctrl = new AbortController();
    if (ctx.cache.catalog) return;
    load(undefined);
    pages((offset) => listDevices({ limit: pageSize, offset }, ctrl.signal))
      .then((data) => {
        if (!ctrl.signal.aborted) {
          ctx.cache.catalog = data;
          load(data);
        }
      })
      .catch((e) => {
        if (!ctrl.signal.aborted) {
          fail(failure(e));
          load(null);
        }
      });
    return () => ctrl.abort();
  }, [retry]);
  useEffect(() => {
    if (!primary || original) return;
    const id = primary.id,
      ctrl = new AbortController();
    getLatestTelemetry(id, ctrl.signal)
      .then((v) => {
        if (ctrl.signal.aborted) return;
        const choices = Object.keys(v?.readings ?? {}).filter((k) =>
          Number.isFinite(v?.readings[k]),
        );
        const to = Date.parse(v?.timestamp ?? "");
        update({
          id,
          frame:
            choices.length && Number.isFinite(to)
              ? {
                  choices,
                  metric: preferred.find((k) => choices.includes(k)) ?? choices[0],
                  range: { from: to - durations[Span.Hour], to },
                }
              : undefined,
        });
      })
      .catch((e) => {
        if (!ctrl.signal.aborted) update({ id, error: failure(e) });
      });
    return () => ctrl.abort();
  }, [primary, original, retry]);
  const term = query.trim().toLocaleLowerCase();
  const available = catalog?.filter(
    (d) =>
      !contains(items, d) &&
      (!same || !primary || primary.type === d.type) &&
      [d.name, d.id].some((x) => x.toLocaleLowerCase().includes(term)),
  );
  const saved =
    (!items.length || JSON.stringify(current) === JSON.stringify(ctx.frame)) &&
    ctx.items.length === items.length &&
    ctx.items.every((x, i) => items[i].id === x.id);
  return (
    <dialog className="dc cmp" ref={modal} aria-label={t.title} onCancel={close}>
      <header className="dc-inline">
        <ChartNoAxesCombined />
        <h2>{t.title}</h2>
        <i />
        {collection && (
          <button
            className="dc-primary"
            title={t.saveHint}
            disabled={saved}
            onClick={() => ctx.store(items, frame ? current : undefined)}
          >
            <Layers />
            {saved && items.length ? t.stored : items.length ? t.saved : t.clear}
          </button>
        )}
        <button onClick={close}>
          <X />
          {t.return}
        </button>
      </header>
      <div className="cmp-body">
        <aside>
          <div className="dc-inline">
            <h3>{t.inventory}</h3>
            <i />
            <small>
              {items.length} / {capacity}
            </small>
          </div>
          <label className="cmp-find">
            <Search />
            <input
              autoFocus
              value={query}
              onChange={(e) => search(e.target.value)}
              placeholder={t.find}
            />
          </label>
          {primary && (
            <label>
              <input type="checkbox" checked={same} onChange={(e) => filter(e.target.checked)} />{" "}
              {t.same} · {typeName(primary.type)}
            </label>
          )}
          {collection && ctx.items.some((x) => !contains(items, x)) && (
            <button
              disabled={merge(items, ctx.items).length > capacity}
              onClick={() => set(merge(items, ctx.items))}
            >
              <Plus />
              {t.group} · {ctx.items.length}
            </button>
          )}
          {items.length === capacity && (
            <small>
              {t.limit} {capacity}
            </small>
          )}
          <div className="cmp-list">
            {catalog === null ? (
              <>
                <small>{catalogError}</small>
                <button onClick={() => reload(retry + 1)}>{t.retry}</button>
              </>
            ) : !available ? (
              t.loading
            ) : !available.length ? (
              t.noMatch
            ) : (
              available.map((d) => (
                <button
                  key={d.id}
                  disabled={items.length === capacity}
                  title={d.id}
                  onClick={() => set([...items, d])}
                >
                  <span>
                    {d.name}
                    <small>{typeName(d.type)}</small>
                  </span>
                  <Plus />
                </button>
              ))
            )}
          </div>
        </aside>
        <section>
          <div className="cmp-chips">
            {items.map((d, i) => (
              <div key={d.id}>
                <b style={{ background: colors[i] }} />
                <button
                  title={i ? t.first : t.base}
                  onClick={() => set([d, ...items.filter((x) => x !== d)])}
                >
                  {d.name}
                </button>
                <button
                  aria-label={t.remove + " " + d.name}
                  onClick={() => set(items.filter((x) => x !== d))}
                >
                  <X />
                </button>
              </div>
            ))}
            {items.length > 0 && <button onClick={() => set([])}>{t.clear}</button>}
          </div>
          {!primary ? (
            <p>{t.choose}</p>
          ) : frame ? (
            <Board
              current={setCurrent}
              key={primary.id}
              items={items}
              frame={frame}
              original={!!original}
            />
          ) : fallback?.id === primary.id ? (
            <p>
              {fallback.error ?? t.noMetrics}{" "}
              <button onClick={() => reload(retry + 1)}>{t.retry}</button>
            </p>
          ) : (
            t.loading
          )}
        </section>
      </div>
    </dialog>
  );
}
function Board({
  current,
  items,
  frame,
  original,
}: {
  current: (frame: Frame) => void;
  items: Target[];
  frame: Frame;
  original: boolean;
}) {
  const [metric, select] = useState(frame.metric),
    [range, zoom] = useState(frame.range);
  useEffect(() => {
    current({ ...frame, metric, range });
  }, [frame, metric, range, current]);
  return (
    <>
      <div className="dc-inline">
        <select aria-label={t.metric} value={metric} onChange={(e) => select(e.target.value)}>
          {frame.choices.map((k) => (
            <option key={k} value={k}>
              {label(k)} {unit(k)}
            </option>
          ))}
        </select>
        <TimeTools {...range} apply={zoom} />
        <strong>
          {date(range.from)} — {date(range.to)}
        </strong>
        {range !== frame.range ? (
          <button onClick={() => zoom(frame.range)}>
            <Undo2 />
            {t.reset}
          </button>
        ) : (
          <small>{original ? t.original : t.recent}</small>
        )}
      </div>
      <Series
        key={JSON.stringify([metric, range])}
        items={items}
        range={range}
        metric={metric}
        source={frame.source}
        zoom={zoom}
      />
    </>
  );
}
type Group = ReturnType<typeof groupSamples>[number];
type Result = { group?: Group; pending: boolean; failed: boolean };
function Series({
  items,
  metric,
  range,
  source,
  zoom,
}: {
  items: Target[];
  metric: string;
  range: WindowRange;
  source?: string;
  zoom: (range: WindowRange) => void;
}) {
  const [results, report] = useState<Record<string, Result>>({}),
    [pinned, pin] = useState<Sample>();
  const groups = items.map(
    ({ id }) => results[id]?.group ?? { source: "", points: [], limit: 0, gaps: 0 },
  );
  const point = pinned && groups.some((g) => g.points.includes(pinned)) ? pinned : undefined;
  const pending = items.some((d) => !results[d.id] || results[d.id].pending);
  return (
    <>
      <small>{items.length === 1 ? t.hint : t.help}</small>
      {groups.some((g) => g.points.length) ? (
        <Trace
          devices={{ names: items.map((d) => d.name), binary: metric === doorsMetric }}
          groups={groups}
          range={range}
          guides={[]}
          markers={[]}
          work={[]}
          dots
          selected={point}
          pick={pin}
          zoom={zoom}
          suffix={unit(metric)}
        />
      ) : (
        <p className="cmp-empty">
          {pending ? t.loading : items.some((d) => results[d.id]?.failed) ? t.failed : t.noSeries}
        </p>
      )}
      <div className="cmp-table">
        <table>
          <thead>
            <tr>
              {[
                t.inventory,
                t.source,
                t.points,
                t.low,
                t.average,
                t.high,
                point ? clock(point.at) : t.value,
              ].map((s) => (
                <th key={s}>{s}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {items.map((d, i) => (
              <Reading
                key={d.id}
                device={d}
                index={i}
                metric={metric}
                range={range}
                source={i ? undefined : source}
                report={report}
                at={point?.at}
              />
            ))}
          </tbody>
        </table>
      </div>
      {point && <small>{t.exact}</small>}
    </>
  );
}
function Reading({
  device,
  index,
  metric,
  range,
  source,
  report,
  at,
}: {
  device: Target;
  index: number;
  metric: string;
  range: WindowRange;
  source?: string;
  report: React.Dispatch<React.SetStateAction<Record<string, Result>>>;
  at?: number;
}) {
  const cache = useContext(Context)!.cache.samples;
  const { id } = device;
  const { rows, pending, failed, limited, cursor, load } = useSamples(
    id,
    metric,
    range,
    cache,
    JSON.stringify([id, metric, range]),
  );
  const groups = useMemo(
    () => groupSamples(rows).sort((a, b) => b.points.length - a.points.length),
    [rows],
  );
  const [chosen, choose] = useState(source);
  const group = chosen === undefined ? groups[0] : groups.find((g) => g.source === chosen);
  useEffect(() => {
    report((prev) => ({ ...prev, [id]: { group, pending, failed } }));
    return () =>
      report((prev) => {
        const next = { ...prev };
        delete next[id];
        return next;
      });
  }, [id, group, pending, failed, report]);
  const points = group?.points ?? [],
    values = points.map((p) => p.value),
    hit = points.find((p) => p.at === at);
  const short = (s: string) => (s ? s : t.unknown);
  return (
    <tr>
      <td>
        <b style={{ background: colors[index] }} />
        {device.name}
        {pending ? (
          <small>{t.loading}</small>
        ) : failed || cursor ? (
          <button onClick={load}>
            {failed ? t.retry : t.more} · {t.incomplete}
          </button>
        ) : null}
      </td>
      <td>
        {groups.length > 1 || (!group && groups.length) ? (
          <select
            aria-label={t.source + " " + device.name}
            value={group?.source ?? chosen}
            title={group?.source}
            onChange={(e) => choose(e.target.value)}
          >
            {!group && (
              <option disabled value={chosen}>
                {t.empty}
              </option>
            )}
            {groups.map((g) => (
              <option key={g.source} value={g.source}>
                {short(g.source)} · {g.points.length}
              </option>
            ))}
          </select>
        ) : group ? (
          <span title={group.source}>{short(group.source)}</span>
        ) : (
          "—"
        )}
      </td>
      {values.length ? (
        <>
          <td>{values.length}</td>
          <td>{fmt(values.reduce((a, b) => Math.min(a, b)))}</td>
          <td>
            {canAverage(metric) ? fmt(values.reduce((a, b) => a + b, 0) / values.length) : "—"}
          </td>
          <td>{fmt(values.reduce((a, b) => Math.max(a, b)))}</td>
          <td>{hit ? fmt(hit.value) : "—"}</td>
        </>
      ) : (
        <td colSpan={5}>
          {pending ? t.loading : limited ? detail.limited : failed ? t.failed : t.empty}
        </td>
      )}
    </tr>
  );
}
