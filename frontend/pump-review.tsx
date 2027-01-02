import React, { useState } from "react";
import { createRoot } from "react-dom/client";
import {
  Radio,
  Gauge,
  Copy,
  Layers,
  Settings2,
  ArrowLeft,
  CheckCircle2,
  RotateCcw,
  BookOpen,
  Boxes,
  Activity,
  ChevronRight,
  Waves,
  Clock3,
  Trash2,
} from "lucide-react";
import { languageReady } from "./src/i18n";
import { BrandLogo } from "./src/components/BrandLogo";
import r from "./pump-review.ru.json";
import "./onboarding-review.css";
import "./pump-review.css";
enum View {
  First = "first",
  Copy = "copy",
  Batch = "batch",
  Edit = "edit",
  Fleet = "fleet",
}
const starts = [View.First, View.Copy, View.Batch, View.Edit];
const manual = "https://api.grundfos.com/literature/Grundfosliterature-6012947.pdf#page=25";
const flow = 302,
  hours = 327,
  temp = 322,
  external = 316;
function point(
  reg: number,
  name: string,
  unit: string,
  raw: number,
  scale = 1,
  offset = 0,
  wide = false,
  on = true,
) {
  return { reg, name, unit, raw, scale, offset, wide, on, show: on, address: reg - 1 };
}
const map = [
  point(301, r.head, r.bar, 376, 0.001),
  point(flow, r.flow, r.cubic, 84, 0.1),
  point(304, r.speed, r.rpm, 2180),
  point(312, r.power, r.w, 134, 1, 0, true),
  point(temp, r.water, "°C", 33565, 0.01, -273.15),
  point(309, r.current, r.amp, 8, 0.1),
  point(205, r.alarm, "", 0),
  point(206, r.warn, "", 0),
  point(hours, r.hours, r.hr, 4862, 1, 0, true, false),
  point(332, r.energy, r.kwh, 651, 1, 0, true, false),
  point(334, r.starts, r.times, 139, 1, 0, true, false),
  point(321, r.electronic, "°C", 31715, 0.01, -273.15, false, false),
  point(external, r.remote, r.bar, 65535, 0.001, -1, false, false),
];
type Field = (typeof map)[number];
const pad = (id: number) => String(id).padStart(2, "0");
const regNo = (n: number) => String(n).padStart(5, "0");
const num = (n: number) => n.toLocaleString("ru-RU", { maximumFractionDigits: 5 });
const active = (fields: Field[]) => fields.filter((f) => f.on);
const changed = (a: Field, b: Field) => JSON.stringify(a) !== JSON.stringify(b);
function pump(id: number) {
  return {
    id,
    name: r.pump + pad(id),
    site: r.site,
    ip: "192.168.10." + (100 + id),
    port: 502,
    poll: 15,
    timeout: 3,
    fields: map,
  };
}
type Pump = ReturnType<typeof pump>;
function seed(id: number) {
  const p = pump(id);
  if (id === 19)
    p.fields = map.map((f) => (f.reg === flow ? { ...f, unit: r.lps, scale: 1 / 36 } : f));
  if (id === 20)
    p.fields = map.map((f) =>
      f.reg === hours ? { ...f, on: true, show: true, name: r.localHours } : f,
    );
  return p;
}
const validIp = (s: string) =>
  s.split(".").length === 4 && s.split(".").every((x) => /^(0|[1-9]\d{0,2})$/.test(x) && +x < 256);
const target = (p: Pump) => p.ip + ":" + p.port;
const offline = (p: Pump) => p.ip.endsWith(".250");
function raw(f: Field, p: Pump) {
  if (offline(p) || !validIp(p.ip)) return;
  const src = map.find((m) => m.address === f.address && m.wide === f.wide);
  if (!src) return;
  return src.raw + ([301, flow, 304, 312, temp, hours].includes(src.reg) ? (p.id - 1) * 3 : 0);
}
function reading(f: Field, p: Pump) {
  const n = raw(f, p);
  return n === undefined || n === 65535 ? "—" : num(n * f.scale + f.offset) + " " + f.unit;
}
function Input({
  label,
  value,
  change,
}: {
  label: string;
  value: string | number;
  change: (s: string) => void;
}) {
  return (
    <label>
      {label}
      <input
        type={typeof value === "number" ? "number" : "text"}
        step="any"
        value={value}
        onChange={(e) => change(e.target.value)}
      />
    </label>
  );
}
function Tick({ label, on, set }: { label: string; on: boolean; set: (x: boolean) => void }) {
  return (
    <label className="tick">
      <input type="checkbox" checked={on} onChange={(e) => set(e.target.checked)} />
      {label}
    </label>
  );
}
function FleetDemo({ start }: { start: View }) {
  const [view, screen] = useState(start);
  const [fleet, save] = useState(() =>
    Array.from(
      {
        length: start === View.First ? 0 : start === View.Copy ? 1 : start === View.Batch ? 2 : 20,
      },
      (_, i) => seed(i + 1),
    ),
  );
  const [base, source] = useState(fleet[0] || pump(1));
  const [draft, set] = useState(start === View.Copy ? pump(2) : base);
  const [rows, list] = useState(() => Array.from({ length: 18 }, (_, i) => pump(i + 3)));
  const [index, select] = useState(0);
  const [notice, msg] = useState("");
  const [expanded, expand] = useState<number | null>(null);
  const [all, spread] = useState(false);
  const [skip, exclude] = useState<number[]>([]);
  const [search, filter] = useState("");
  const [diffOnly, diffs] = useState(false);
  const batch = view === View.Batch,
    edit = view === View.Edit,
    first = view === View.First,
    overview = view === View.Fleet;
  const p = batch ? rows[index] : draft;
  function patch(delta: Partial<Pump>) {
    if (batch) list(rows.map((q, i) => (i === index ? { ...q, ...delta } : q)));
    else set({ ...p, ...delta });
  }
  function field(f: Field, delta: Partial<Field>) {
    patch({ fields: p.fields.map((m) => (m.reg === f.reg ? { ...f, ...delta } : m)) });
  }
  function go(v: View, q = fleet[0]) {
    screen(v);
    msg("");
    expand(null);
    spread(false);
    exclude([]);
    filter("");
    diffs(false);
    select(0);
    window.scrollTo(0, 0);
    if (!q) return;
    source(q);
    const prefix = q.ip.slice(0, q.ip.lastIndexOf(".") + 1);
    const used = fleet
      .filter((x) => x.ip.startsWith(prefix))
      .map((x) => Number(x.ip.split(".")[3]));
    const next = Math.max(...used) + 1;
    const copies = Array.from({ length: Math.max(1, 20 - fleet.length) }, (_, i) => ({
      ...q,
      ...identity(fleet.length + 1 + i),
      ip: next + i < 255 ? prefix + (next + i) : "",
    }));
    set(v === View.Edit ? q : copies[0]);
    if (v === View.Batch) list(copies);
  }
  function identity(id: number) {
    return { name: pump(id).name, id };
  }
  function problem(q: Pump) {
    if (!q.name.trim()) return r.required;
    if (
      !validIp(q.ip) ||
      [0, 255].includes(+q.ip.split(".")[3]) ||
      !Number.isInteger(q.port) ||
      q.port < 1 ||
      q.port > 65535 ||
      q.poll <= 0 ||
      q.timeout <= 0
    )
      return r.invalid;
    if ([...fleet, ...(batch ? rows : [])].some((x) => x.id !== q.id && target(x) === target(q)))
      return r.duplicate;
    if (!active(q.fields).length) return r.empty;
    if (
      active(q.fields).some(
        (f) =>
          !f.name.trim() ||
          !f.scale ||
          !Number.isInteger(f.address) ||
          f.address < 0 ||
          f.address > 65535 - Number(f.wide),
      )
    )
      return r.badMetric;
    return "";
  }
  const changes = p.fields.filter((f, i) => changed(f, base.fields[i]));
  const other = fleet.filter((q) => q.id !== base.id);
  const applicable = (q: Pump) =>
    changes.filter(
      (f) =>
        !changed(q.fields.find((x) => x.reg === f.reg)!, base.fields.find((x) => x.reg === f.reg)!),
    );
  const picked = (q: Pump) => all && !skip.includes(q.id) && applicable(q).length > 0;
  const count = other.filter(picked).length;
  const pending = batch ? rows : [p];
  const errors = pending.filter((q) => problem(q)).length;
  const silent = pending.filter((q) => active(q.fields).every((f) => reading(f, q) === "—")).length;
  function commit() {
    if (errors) return;
    if (edit) {
      save(
        fleet.map((q) =>
          q.id === p.id
            ? p
            : !picked(q)
              ? q
              : {
                  ...q,
                  fields: q.fields.map((f) => applicable(q).find((x) => x.reg === f.reg) ?? f),
                },
        ),
      );
      msg(r.updated + (count + 1) + r.skipped + (other.length - count));
    } else {
      save([...fleet, ...pending]);
      msg(
        r.created +
          pending.length +
          r.received +
          (pending.length - silent) +
          (silent ? r.delay + silent : ""),
      );
    }
    source(p);
    screen(View.Fleet);
    window.scrollTo(0, 0);
  }
  const quick = (f: Field) => field(f, { on: true, show: true });
  const hoursField = p.fields.find((f) => f.reg === hours)!;
  const visible = p.fields.filter(
    (f) =>
      (f.name + " " + regNo(f.reg)).toLowerCase().includes(search.toLowerCase()) &&
      (!diffOnly || changes.includes(f)),
  );
  const status = (q: Pump) =>
    problem(q) ||
    (offline(q)
      ? r.offline
      : active(q.fields).some((f) => reading(f, q) === "—")
        ? r.partial
        : r.ok);
  const settings = (
    <div className="pc-grid">
      <Input label={r.port} value={p.port} change={(v) => patch({ port: +v })} />
      <Input label={r.poll} value={p.poll} change={(v) => patch({ poll: +v })} />
      <Input label={r.timeout} value={p.timeout} change={(v) => patch({ timeout: +v })} />
      <small>{r.unit}</small>
    </div>
  );
  const metrics = (
    <>
      <div className="line">
        <h2>
          <Gauge />
          {r.metrics} · {active(p.fields).length}
        </h2>
        {!hoursField.on && (
          <button
            onClick={() => {
              quick(hoursField);
              filter("");
              expand(hours);
            }}
          >
            <Clock3 />
            {r.addHours}
          </button>
        )}
      </div>
      <div className="line">
        <input
          className="pc-find"
          placeholder={r.search}
          aria-label={r.search}
          value={search}
          onChange={(e) => filter(e.target.value)}
        />
        {!first && <Tick on={diffOnly} set={diffs} label={r.only + changes.length} />}
        <a href={manual} target="_blank" rel="noreferrer">
          <BookOpen />
          {r.doc}
        </a>
      </div>
      <small>{r.legend}</small>
      <div className="pc-scroll">
        <div className="pc-map">
          <div className="pc-tr pc-th">
            <span>{r.store}</span>
            <span>{r.metric}</span>
            <span>{r.register}</span>
            <span>{r.raw}</span>
            <span>{r.value}</span>
            <span>{r.show}</span>
          </div>
          {visible.map((f) => {
            const n = raw(f, p),
              old = base.fields.find((x) => x.reg === f.reg)!;
            return (
              <React.Fragment key={f.reg}>
                <div className={"pc-tr " + (expanded === f.reg ? "pc-open" : "")}>
                  <input
                    type="checkbox"
                    aria-label={r.store + " " + f.name}
                    checked={f.on}
                    onChange={() => field(f, { on: !f.on, show: !f.on })}
                  />
                  <button
                    className="link"
                    onClick={() => expand(expanded === f.reg ? null : f.reg)}
                  >
                    {f.name}
                    {changes.includes(f) && !first && " ◇"}
                    <Settings2 />
                  </button>
                  <code>
                    {regNo(f.reg)}
                    {f.wide && "–" + regNo(f.reg + 1)}
                  </code>
                  <span>{n === 65535 ? "0xFFFF" : (n ?? "—")}</span>
                  <b>{n === 65535 ? r.unavailable : reading(f, p)}</b>
                  <input
                    aria-label={r.show + " " + f.name}
                    type="checkbox"
                    checked={f.show}
                    disabled={!f.on}
                    onChange={() => field(f, { show: !f.show })}
                  />
                </div>
                {expanded === f.reg && (
                  <div className="pc-detail">
                    <div className="line">
                      <strong>{f.wide ? "UINT32 · HI → LO" : "UINT16"} · FC03 · Big Endian</strong>
                      {f.reg === flow && (
                        <button
                          onClick={() =>
                            field(
                              f,
                              f.unit === r.lps
                                ? { scale: 0.1, unit: r.cubic }
                                : { scale: 1 / 36, unit: r.lps },
                            )
                          }
                        >
                          {f.unit === r.lps ? r.toCubic : r.toLps}
                        </button>
                      )}
                      <button onClick={() => field(f, old)}>
                        <RotateCcw />
                        {r.restore}
                      </button>
                    </div>
                    <div className="pc-values">
                      <Input label={r.label} value={f.name} change={(name) => field(f, { name })} />
                      <Input
                        label={r.address}
                        value={f.address}
                        change={(s) => field(f, { address: +s })}
                      />
                      <Input
                        label={r.scale}
                        value={f.scale}
                        change={(s) => field(f, { scale: +s })}
                      />
                      <Input
                        label={r.offset}
                        value={f.offset}
                        change={(s) => field(f, { offset: +s })}
                      />
                      <Input
                        label={r.measure}
                        value={f.unit}
                        change={(unit) => field(f, { unit })}
                      />
                    </div>
                    <small>
                      {f.address !== f.reg - 1 ? r.custom + " " + regNo(f.address + 1) + " · " : ""}
                      {n === 65535
                        ? r.missing
                        : n === undefined
                          ? r.noSample
                          : (f.wide
                              ? Math.floor(n / 65536) + " × 65536 + " + (n % 65536) + " = "
                              : "") +
                            n +
                            " × " +
                            num(f.scale) +
                            (f.offset ? " + (" + num(f.offset) + ")" : "") +
                            " → " +
                            reading(f, p)}
                    </small>
                  </div>
                )}
              </React.Fragment>
            );
          })}
          {!visible.length && <p>{r.none}</p>}
        </div>
      </div>
    </>
  );
  const result = (
    <section>
      <h2>
        <Activity />
        {r.preview}
      </h2>
      <div className={"pc-status " + (status(p) !== r.ok ? "pc-warn" : "")}>
        <Radio />
        {status(p)}
      </div>
      <small>
        {target(p)} · {p.poll} {r.sec}
        <br />
        {r.sample}
      </small>
      {active(p.fields)
        .filter((f) => f.show)
        .map((f) => (
          <div className="pc-reading" key={f.reg}>
            <span>{f.name}</span>
            <b>{problem(p) ? "—" : reading(f, p)}</b>
          </div>
        ))}
      <small>
        {r.saveCount +
          active(p.fields).length +
          r.showCount +
          active(p.fields).filter((f) => f.show).length}
      </small>
    </section>
  );
  const group = (
    <section>
      <h2>
        <Layers />
        {r.scope}
      </h2>
      {changes.length === 0 ? (
        <p>{r.noChanges}</p>
      ) : (
        <>
          {changes.map((f) => (
            <div key={f.reg}>
              <strong>{f.name}</strong>
              <small>
                {!f.on
                  ? r.removed
                  : !base.fields.find((x) => x.reg === f.reg)!.on
                    ? r.added
                    : r.modified}{" "}
                · {regNo(f.reg)} · {reading(f, p)}
              </small>
            </div>
          ))}
          <label className="tick">
            <input type="radio" checked={!all} onChange={() => spread(false)} />
            {r.just + p.name}
          </label>
          <label className="tick">
            <input type="radio" checked={all} onChange={() => spread(true)} />
            {r.others}
          </label>
          {all && (
            <>
              <small>{r.protect}</small>
              {other
                .filter((q) => applicable(q).length < changes.length)
                .map((q) => (
                  <div key={q.id} className="pc-warn">
                    {q.name}
                    <small>
                      {r.kept +
                        changes
                          .filter((f) => !applicable(q).includes(f))
                          .map((f) => q.fields.find((x) => x.reg === f.reg)!.name)
                          .join(", ")}
                    </small>
                  </div>
                ))}
              <details className="pc-picks">
                <summary>{r.choose + count + " / " + other.length}</summary>
                {other
                  .filter((q) => applicable(q).length)
                  .map((q) => (
                    <Tick
                      key={q.id}
                      label={q.name + " · " + applicable(q).length + "/" + changes.length}
                      on={picked(q)}
                      set={(on) => exclude(on ? skip.filter((k) => k !== q.id) : [...skip, q.id])}
                    />
                  ))}
              </details>
            </>
          )}
        </>
      )}
      <small>{r.local}</small>
    </section>
  );
  return (
    <>
      <header>
        <strong>{r.demo}</strong>
        {starts.map((v, i) => (
          <button key={v} aria-pressed={v === view} onClick={() => location.assign("?scene=" + v)}>
            {r.scenes[i]}
          </button>
        ))}
        <span style={{ marginLeft: "auto" }}>{r.mock}</span>
      </header>
      <nav>
        <BrandLogo markOnly />
        <a href="onboarding-review.html?view=b&scene=pump&open=1" title={r.back}>
          <Boxes />
        </a>
      </nav>
      <main>
        <div className="context">
          <span>{r.location}</span>
          <span>Grundfos MAGNA3 · CIM 500 · Modbus TCP</span>
        </div>
        <article className="pc">
          <div className="line title">
            <h1>{overview ? r.park : edit ? p.name : batch ? r.many : first ? r.first : r.copy}</h1>
            {fleet.length > 0 && !overview && (
              <button onClick={() => go(View.Fleet)}>
                <ArrowLeft />
                {r.cancel}
              </button>
            )}
            {overview && (
              <div className="actions">
                <button onClick={() => go(View.Copy, base)}>
                  <Copy />
                  {r.similar}
                </button>
                <button className="primary" onClick={() => go(View.Batch, base)}>
                  <Layers />
                  {r.batch}
                </button>
              </div>
            )}
          </div>
          {overview ? (
            <>
              <section>
                <div className="line">
                  <h2>
                    <CheckCircle2 />
                    {notice || r.total + fleet.length}
                  </h2>
                  <span className="badge">{r.from + base.name}</span>
                </div>
                <small>{r.openHint}</small>
                <div className="pc-scroll">
                  <table>
                    <thead>
                      <tr>
                        {r.columns.map((t) => (
                          <th key={t}>{t}</th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {fleet.map((q) => (
                        <tr key={q.id}>
                          <td>
                            <button className="link" onClick={() => go(View.Edit, q)}>
                              {q.name}
                            </button>
                            <small>{q.site}</small>
                          </td>
                          <td>
                            {q.ip}
                            <small>{status(q)}</small>
                          </td>
                          <td>{active(q.fields).length}</td>
                          {[flow, temp, hours].map((k) => {
                            const f = q.fields.find((x) => x.reg === k)!;
                            return (
                              <td key={k} title={f.name}>
                                {f.on ? reading(f, q) : "—"}
                                {changed(f, fleet[0].fields.find((x) => x.reg === k)!) && (
                                  <small>{f.name + " ◇"}</small>
                                )}
                              </td>
                            );
                          })}
                          <td>
                            <div className="actions">
                              <button title={r.similar} onClick={() => go(View.Copy, q)}>
                                <Copy />
                              </button>
                              <button title={r.edit} onClick={() => go(View.Edit, q)}>
                                <Settings2 />
                              </button>
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            </>
          ) : (
            <>
              {batch && (
                <section>
                  <div className="line">
                    <h2>
                      <Layers />
                      {r.from + base.name}
                    </h2>
                    <span>{r.total + rows.length}</span>
                  </div>
                  <div className="pc-grid">
                    <Input
                      label={r.siteLabel}
                      value={rows[0].site}
                      change={(site) => list(rows.map((q) => ({ ...q, site })))}
                    />
                    <Input
                      label={r.startIp}
                      value={rows[0].ip}
                      change={(ip) =>
                        list(
                          rows.map((q, i) => ({
                            ...q,
                            ip:
                              i === 0 || !validIp(ip)
                                ? ip
                                : ip.slice(0, ip.lastIndexOf(".") + 1) + (+ip.split(".")[3] + i),
                          })),
                        )
                      }
                    />
                    <Input
                      label={r.quantity}
                      value={rows.length}
                      change={(s) => {
                        const n = Math.min(50, Math.max(1, Math.floor(+s)));
                        select(0);
                        list(
                          Array.from(
                            { length: n },
                            (_, i) =>
                              rows[i] ?? {
                                ...base,
                                ...identity(fleet.length + 1 + i),
                                site: rows[0].site,
                                ip:
                                  rows[0].ip.slice(0, rows[0].ip.lastIndexOf(".") + 1) +
                                  (+rows[0].ip.split(".")[3] + i),
                              },
                          ),
                        );
                      }}
                    />
                    <small>{r.unit}</small>
                  </div>
                  <small>{r.rowHint}</small>
                  {rows.some((x) => x.id === 19) && rows.some((x) => x.id === 20) && (
                    <div className="line">
                      <small>{r.example}</small>
                      <button
                        onClick={() => {
                          list(
                            rows.map((x) => ({
                              ...x,
                              fields: x.fields.map((f) =>
                                x.id === 19 && f.reg === flow
                                  ? { ...f, unit: r.lps, scale: 1 / 36, on: true, show: true }
                                  : x.id === 20 && f.reg === hours
                                    ? { ...f, on: true, show: true, name: r.localHours }
                                    : f,
                              ),
                            })),
                          );
                          select(rows.findIndex((x) => x.id === 19));
                          expand(flow);
                        }}
                      >
                        {r.tryExample}
                      </button>
                    </div>
                  )}
                  <div className="pc-scroll pc-list">
                    <table>
                      <thead>
                        <tr>
                          {r.batchColumns.map((t) => (
                            <th key={t}>{t}</th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {rows.map((q, i) => (
                          <tr key={q.id} className={index === i ? "pc-open" : ""}>
                            {(["name", "ip"] as const).map((k) => (
                              <td key={k}>
                                <input
                                  aria-label={k + q.id}
                                  value={q[k]}
                                  onChange={(e) =>
                                    list(
                                      rows.map((x) =>
                                        x === q ? { ...q, [k]: e.target.value } : x,
                                      ),
                                    )
                                  }
                                />
                              </td>
                            ))}
                            <td>
                              <span className={status(q) !== r.ok ? "pc-warn" : "badge"}>
                                {status(q)}
                              </span>
                            </td>
                            <td>
                              {q.fields
                                .filter((f, j) => changed(f, base.fields[j]))
                                .map((f) => f.name)
                                .join(", ") || r.same}
                            </td>
                            <td>
                              <div className="actions">
                                <button
                                  onClick={() => {
                                    select(i);
                                    filter("");
                                    diffs(false);
                                    expand(flow);
                                    document.getElementById("editor")?.scrollIntoView();
                                  }}
                                >
                                  <Settings2 />
                                  {r.edit}
                                </button>
                                <button
                                  title={r.remove}
                                  disabled={rows.length === 1}
                                  onClick={() => {
                                    select(0);
                                    list(rows.filter((x) => x !== q));
                                  }}
                                >
                                  <Trash2 />
                                </button>
                              </div>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </section>
              )}
              <div className="pc-layout" id="editor">
                <div>
                  <section>
                    <div className="line">
                      <h2>
                        <Waves />
                        {batch ? p.name : "Grundfos MAGNA3"}
                      </h2>
                      <span className="badge">
                        {first ? r.profile : edit ? r.instance : r.from + base.name}
                      </span>
                    </div>
                    {!batch && (
                      <div className="pair">
                        <Input label={r.name} value={p.name} change={(name) => patch({ name })} />
                        <Input
                          label={r.siteLabel}
                          value={p.site}
                          change={(site) => patch({ site })}
                        />
                      </div>
                    )}
                    <div className="pair">
                      <Input label={r.ip} value={p.ip} change={(ip) => patch({ ip })} />
                      <div>
                        <small>{r.source}</small>
                        <strong>CIM 500 · Modbus TCP</strong>
                        <small>{r.readOnly}</small>
                      </div>
                    </div>
                    <details>
                      <summary>
                        {r.connection} · TCP {p.port} · {p.poll} {r.sec}
                      </summary>
                      {settings}
                      <small>{r.test}</small>
                    </details>
                    {first && <small>{r.prepared}</small>}
                  </section>
                  <section>
                    {first || edit || batch ? (
                      metrics
                    ) : (
                      <details>
                        <summary>
                          {r.metrics + " · " + active(p.fields).length + " · " + r.edit}
                        </summary>
                        <div className="pc-detail">{metrics}</div>
                      </details>
                    )}
                  </section>
                </div>
                <div>
                  <div className="pc-sticky">
                    {edit && group}
                    {result}
                  </div>
                </div>
              </div>
              <footer>
                <strong>
                  {errors
                    ? r.errors + errors
                    : silent
                      ? r.delay + silent
                      : edit
                        ? r.affected + (1 + count)
                        : batch
                          ? r.ready + rows.length
                          : r.auto}
                </strong>
                <button
                  disabled={!!errors || (edit && JSON.stringify(p) === JSON.stringify(base))}
                  className="primary"
                  onClick={commit}
                >
                  {edit ? r.apply + (1 + count) : batch ? r.createMany + rows.length : r.create}
                  <ChevronRight />
                </button>
              </footer>
            </>
          )}
        </article>
      </main>
    </>
  );
}
const start =
  starts.find((s) => s === new URLSearchParams(location.search).get("scene")) ?? View.First;
const app = createRoot(document.getElementById("root")!);
void languageReady.then(() => app.render(<FleetDemo start={start} />));
