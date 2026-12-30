import { useEffect, useState, useRef } from "react";
import { Link } from "react-router-dom";
import { ArrowUpRight, ChevronLeft, ChevronRight, X } from "lucide-react";
import { getTelemetryEnvelope, type TelemetryChart } from "./src/telemetry/telemetryApi";
import { Fresh, Level, Tab, offlineReview, dayMs, linkedBoards, stamp, type Row } from "./devices-review-model";
import r from "./devices-review.ru.json";
import { DeviceStatus } from "./src/devices/devicesApi";
import { typeName } from "./devices-review-model";

export function Alarm({ row }: { row: Row }) {
  return (
    <span className={row.critical ? "dr-red" : row.alerts ? "dr-amber" : "dr-muted"}>
      {row.alerts === null ? (
        r.unavailable
      ) : row.alerts ? (
        <>
          {row.alerts} {r.opened}
          {!!row.critical && (
            <>
              {" "}
              · {row.critical} {r.critical}
            </>
          )}
        </>
      ) : (
        r.none
      )}
    </span>
  );
}
export function Risk({ row }: { row: Row }) {
  const risk = row.risk;
  return risk ? (
    <span
      title={r.calculated + " " + stamp(risk.calculatedAt)}
      className={risk.level === Level.Critical || risk.level === Level.High ? "dr-amber" : ""}
    >
      {r.levels[risk.level]} · {risk.score}
    </span>
  ) : (
    <span className="dr-muted">
      {row.fresh === Fresh.Pending
        ? r.fresh.pending
        : risk === null
          ? r.notCalculated
          : r.unavailable}
    </span>
  );
}
export function Signal({ row }: { row: Row }) {
  return (
    <span
      className={
        row.fresh === Fresh.Recent
          ? "dr-green"
          : row.status === DeviceStatus.ACTIVE && row.fresh === Fresh.Old
            ? "dr-amber"
            : "dr-muted"
      }
    >
      {r.fresh[row.fresh]}
      {row.latest && <> · {stamp(row.latest.timestamp)}</>}
    </span>
  );
}
export function Work({ row }: { row: Row }) {
  return (
    <span className={row.job ? "" : "dr-muted"}>
      {row.job ? stamp(row.job) : row.job === undefined ? r.unavailable : r.noWork}
    </span>
  );
}
const graphWidth = 380,
  graphHeight = 86,
  pad = 6,
  minPoints = 2,
  decimalDigits = 3;
function Trend({ id, metric, at }: { id: string; metric: string; at: string }) {
  const [chart, setChart] = useState<TelemetryChart | null>();
  useEffect(() => {
    const c = new AbortController();
    if (offlineReview) {
      const samplesPerDay = 24;
      const watts = 120, variationWatts = 8;
      const points = Array.from({ length: samplesPerDay }, (_, index) => ({
        timestamp: new Date(Date.parse(at) - dayMs + index * dayMs / samplesPerDay).toISOString(),
        value: watts + Math.sin(index) * variationWatts,
      }));
      setChart({ deviceId: id, metric, points });
      return;
    }
    getTelemetryEnvelope(id, metric, new Date(Date.parse(at) - dayMs).toISOString(), at, c.signal)
      .then((value) => {
        if (!c.signal.aborted) setChart(value);
      })
      .catch(() => {
        if (!c.signal.aborted) setChart(null);
      });
    return () => c.abort();
  }, [metric, at, id]);
  const points =
    (chart?.points?.length
      ? chart.points
      : chart?.buckets?.flatMap((b) =>
          b.count
            ? [
                { timestamp: b.minAt, value: b.min },
                { timestamp: b.maxAt, value: b.max },
              ]
            : [],
        )
    )?.filter((p) => Number.isFinite(p.value)) ?? [];
  const values = points.map((p) => p.value),
    max = Math.max(...values),
    min = Math.min(...values);
  const x = (time: string) =>
    pad + (graphWidth - pad * 2) * (1 + (Date.parse(time) - Date.parse(at)) / dayMs);
  const y = (v: number) =>
    max === min ? graphHeight / 2 : pad + ((graphHeight - pad * 2) * (max - v)) / (max - min);
  return (
    <div className="dr-trend">
      <small>{r.trend}</small>
      {points.length < minPoints ? (
        <p>{chart === undefined ? r.fresh.pending : chart === null ? r.unavailable : r.noTrend}</p>
      ) : (
        <>
          <svg viewBox={`0 0 ${graphWidth} ${graphHeight}`} role="img" aria-label={metric}>
            {points.map((p, i) => (
              <circle key={i} cx={x(p.timestamp)} cy={y(p.value)} r="2" fill="currentColor">
                <title>
                  {stamp(p.timestamp)} · {p.value} {chart?.unit}
                </title>
              </circle>
            ))}
          </svg>
          <small>
            {min} – {max} {chart?.unit} · {stamp(at)}
          </small>
        </>
      )}
    </div>
  );
}
function Boards({ id }: { id: string }) {
  const [loading, setLoading] = useState(false),
    [result, setResult] = useState<Awaited<ReturnType<typeof linkedBoards>>>();
  useEffect(() => {
    if (!loading) return;
    const c = new AbortController();
    linkedBoards(id, c.signal)
      .then((res) => {
        if (!c.signal.aborted) setResult(res);
      })
      .catch(() => {
        if (!c.signal.aborted) setResult({ found: [], partial: true });
      });
    return () => c.abort();
  }, [loading, id]);
  return (
    <div className="dr-stack">
      <Link to="/dashboards">{r.boards} ↗</Link>
      {result ? (
        <>
          <small>{result.partial ? r.partial : result.found.length ? r.related : r.noBoards}</small>
          {result.found.map((d) => (
            <Link key={d.id} to={"/dashboards/" + d.id}>
              {d.name}
            </Link>
          ))}
        </>
      ) : (
        <button disabled={loading} onClick={() => setLoading(true)}>
          {loading ? r.fresh.pending : r.findBoards}
        </button>
      )}
    </div>
  );
}
export function Detail({
  rows,
  row,
  pick,
  ask,
}: {
  rows: Row[];
  row: Row;
  pick: (id: string) => void;
  ask: () => void;
}) {
  const index = rows.indexOf(row),
    url = "/devices/" + row.id;
  const metrics = Object.entries(row.latest?.readings ?? {}).filter(([, v]) => Number.isFinite(v));
  const [choice, setChoice] = useState("");
  const metric = metrics.find(([name]) => name === choice) ?? metrics[0];
  return (
    <aside className="dr-detail" aria-label={r.focus}>
      <div className="dr-line">
        <small>
          {r.focus} · {index + 1} / {rows.length}
        </small>
        <i />
        <button aria-label={r.prev} disabled={!index} onClick={() => pick(rows[index - 1].id)}>
          <ChevronLeft />
        </button>
        <button
          aria-label={r.next}
          disabled={index === rows.length - 1}
          onClick={() => pick(rows[index + 1].id)}
        >
          <ChevronRight />
        </button>
      </div>
      <h2>{row.name}</h2>
      <small>
        {row.place} · {typeName(row.type)} · {r.registration[row.status]}
      </small>
      <div className="dr-line">
        <Link className="dr-primary" to={url}>
          {r.details}
          <ArrowUpRight />
        </Link>
        <button onClick={ask}>{r.ai}</button>
      </div>
      <dl>
        {[
          [r.signal, <Signal key={r.signal} row={row} />],
          [r.alarm, <Alarm key={r.alarm} row={row} />],
          [r.risk, <Risk key={r.risk} row={row} />],
          [r.work, <Work key={r.work} row={row} />],
        ].map(([k, v]) => (
          <div key={String(k)}>
            <dt>{k}</dt>
            <dd>{v}</dd>
          </div>
        ))}
      </dl>
      {row.risk && (
        <small>
          {r.calculated} {stamp(row.risk.calculatedAt)}
        </small>
      )}
      <h3>{r.latest}</h3>
      {metric && row.latest ? (
        <>
          <div className="dr-line">
            <select
              aria-label={r.metric}
              value={metric[0]}
              onChange={(e) => setChoice(e.target.value)}
            >
              {metrics.map(([name]) => (
                <option key={name}>{name}</option>
              ))}
            </select>
            <b>{metric[1].toLocaleString("ru", { maximumFractionDigits: decimalDigits })}</b>
          </div>
          <Trend
            key={JSON.stringify([metric[0], row.latest.timestamp])}
            id={row.id}
            metric={metric[0]}
            at={row.latest.timestamp}
          />
        </>
      ) : (
        <small>{r.fresh[row.fresh]}</small>
      )}
      <div className="dr-links">
        {Object.values(Tab).map((tab) => (
          <Link key={tab} to={url + "?tab=" + tab}>
            {r.tabs[tab]} ↗
          </Link>
        ))}
      </div>
      <Boards id={row.id} />
    </aside>
  );
}
export enum Modal {
  Guide,
  AI,
  Batch,
}
export function ReviewDialog({
  kind,
  rows,
  locations,
  close,
  assistant,
}: {
  kind: Modal;
  rows: Row[];
  locations: Map<string, string>;
  close: () => void;
  assistant: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [target, setTarget] = useState(""),
    [edits, setEdits] = useState(new Map<string, string>()),
    [excluded, setExcluded] = useState(new Set<string>()),
    [done, setDone] = useState(false);
  const [draft, setDraft] = useState(
    [r.draft, ...rows.map((d) => d.name + " · " + d.id)].join("\n"),
  );
  useEffect(() => {
    const el = ref.current!;
    el.showModal();
    return () => el.close();
  }, []);
  const included = rows.filter((d) => !excluded.has(d.id));
  const destination = (d: Row) => edits.get(d.id) ?? target;
  const options = Array.from(locations, ([id, name]) => (
    <option value={id} key={id}>
      {name}
    </option>
  ));
  return (
    <dialog className="dr-dialog" ref={ref} onCancel={close} aria-labelledby="review-title">
      <div className="dr-line">
        <h2 id="review-title">
          {kind === Modal.Guide ? r.about : kind === Modal.AI ? r.assistant : r.batch}
        </h2>
        <i />
        <button aria-label={r.cancel} onClick={close}>
          <X />
        </button>
      </div>
      {kind === Modal.Guide ? (
        <>
          {r.guide.map((p) => (
            <p key={p}>{p}</p>
          ))}
          <strong>{r.currentInfo}</strong>
        </>
      ) : kind === Modal.AI ? (
        <>
          <p>{r.aiNote}</p>
          <textarea
            value={draft}
            aria-label={r.assistant}
            onChange={(e) => {
              setDraft(e.target.value);
              setDone(false);
            }}
          />
          <div className="dr-line">
            <button
              onClick={async () => {
                try {
                  await navigator.clipboard.writeText(draft);
                  setDone(true);
                } catch {
                  ref.current?.querySelector("textarea")?.select();
                }
              }}
            >
              {done ? r.copied : r.copy}
            </button>
            <button
              className="dr-primary"
              onClick={() => {
                close();
                assistant();
              }}
            >
              {r.openAI}
            </button>
          </div>
        </>
      ) : (
        <>
          <p>{done ? r.done : r.simulation}</p>
          <div className="dr-line">
            <b>
              {r.selected} · {included.length}
            </b>
            <i />
            <select
              disabled={done}
              value={target}
              aria-label={r.target}
              onChange={(e) => setTarget(e.target.value)}
            >
              <option value="">{r.target}</option>
              {options}
            </select>
          </div>
          <div className="dr-batch">
            {rows.map((d) => (
              <div className="dr-line" key={d.id}>
                <input
                  type="checkbox"
                  disabled={done}
                  aria-label={d.name}
                  checked={!excluded.has(d.id)}
                  onChange={(e) => {
                    const next = new Set(excluded);
                    if (e.target.checked) next.delete(d.id);
                    else next.add(d.id);
                    setExcluded(next);
                  }}
                />
                <div>
                  <b>{d.name}</b>
                  <small>
                    {d.place}
                    {destination(d) === d.locationId && " · " + r.same}
                  </small>
                </div>
                <i />→
                <select
                  aria-label={r.edit + " " + d.name}
                  disabled={done || excluded.has(d.id)}
                  value={destination(d)}
                  onChange={(e) => {
                    const next = new Map(edits);
                    if (e.target.value) next.set(d.id, e.target.value);
                    else next.delete(d.id);
                    setEdits(next);
                  }}
                >
                  <option value="">{r.target}</option>
                  {options}
                </select>
              </div>
            ))}
          </div>
          <button
            className="dr-primary"
            disabled={
              !done &&
              (!included.length ||
                included.some((d) => !destination(d)) ||
                included.every((d) => destination(d) === d.locationId))
            }
            onClick={() => (done ? close() : setDone(true))}
          >
            {done ? r.cancel : r.simulate}
          </button>
        </>
      )}
    </dialog>
  );
}
