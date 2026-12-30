import { Clear, Csv } from "./device-card-tools";
import t from "./device-card-tabs.ru.json";
import { TelemetryFieldType } from "./src/telemetry/telemetryFieldContract";
import { z } from "zod";
import { useState, useEffect } from "react";
import { Plot, type PlotProps } from "./device-card-plot";
import { getTelemetryMetrics } from "./src/telemetry/telemetryApi";
import {
  telemetryFieldTypeLabel,
  telemetryFieldValueLabel,
} from "./src/telemetry/telemetryFieldPresentation";
import { date, label, unit, fmt, type Snapshot } from "./device-card-model";
import r from "./device-card.ru.json";

export function FieldList({ data }: { data: Snapshot }) {
  const [source, setSource] = useState("");
  const [text, setText] = useState(""),
    [kind, setKind] = useState<TelemetryFieldType>();
  const fields = data.fields?.filter(
    (f) =>
      (!source || source === f.sourceId) &&
      (!kind || kind === f.type) &&
      [f.label, f.key, label(f.key), telemetryFieldValueLabel(f)]
        .join(" ")
        .toLowerCase()
        .includes(text.trim().toLowerCase()),
  );
  const filtered = !!(source || text || kind);
  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <h3>
          {r.fields} · {fields?.length ?? "—"}
        </h3>
        <i />
        <input
          type="search"
          placeholder={t.searchFields}
          aria-label={t.searchFields}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <select
          aria-label={r.fieldType}
          value={kind ?? ""}
          onChange={(e) => setKind(z.nativeEnum(TelemetryFieldType).safeParse(e.target.value).data)}
        >
          <option value="">{t.allTypes}</option>
          {[...new Set(data.fields?.map((f) => f.type))].map((k) => (
            <option key={k} value={k}>
              {telemetryFieldTypeLabel(k)}
            </option>
          ))}
        </select>
        <select
          className="dc-source-filter"
          value={source}
          aria-label={r.sourceFilter}
          onChange={(e) => setSource(e.target.value)}
        >
          <option value="">{r.allSources}</option>
          {[...new Set(data.fields?.map((f) => f.sourceId))].map((k) => (
            <option key={k}>{k}</option>
          ))}
        </select>
        <Clear
          enabled={filtered}
          onClick={() => {
            setText("");
            setKind(undefined);
            setSource("");
          }}
        />
        <Csv
          name="fields"
          head={[r.metric, r.fieldValue, r.unit, r.fieldType, r.sourceFilter, r.observed]}
          rows={
            fields?.map((f) => [
              f.key,
              telemetryFieldValueLabel(f),
              f.unit,
              telemetryFieldTypeLabel(f.type),
              f.sourceId,
              date(f.recordedAt),
            ]) ?? []
          }
        />
      </div>
      <small>{r.separateTime}</small>
      {fields?.length ? (
        <div className="dc-scroll">
          <table>
            <thead>
              <tr>
                <th>{r.metric}</th>
                <th>{r.fieldValue}</th>
                <th>{r.fieldType}</th>
                <th>{r.sourceFilter}</th>
                <th>{r.observed}</th>
              </tr>
            </thead>
            <tbody>
              {fields.map((f) => (
                <tr key={JSON.stringify([f.sourceId, f.key])}>
                  <td>
                    {label(f.key) === f.key ? f.label || f.key : label(f.key)}
                    <small>{f.key}</small>
                  </td>
                  <td>
                    <b>{telemetryFieldValueLabel(f)}</b> {f.unit}
                  </td>
                  <td>{telemetryFieldTypeLabel(f.type)}</td>
                  <td>{f.sourceId}</td>
                  <td>{date(f.recordedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p>{fields ? (filtered ? r.noMatches : r.noFields) : r.unavailable}</p>
      )}
    </section>
  );
}

export function FixedTelemetry({ data, plot }: { data: Snapshot; plot: PlotProps }) {
  const [search, setSearch] = useState(""),
    [second, setSecond] = useState("");
  const [extra, setExtra] = useState<string[] | null>([]);
  const { id, from, to, metric, setMetric } = plot;
  useEffect(() => {
    const ctrl = new AbortController();
    setExtra([]);
    getTelemetryMetrics(id, new Date(from).toISOString(), new Date(to).toISOString(), ctrl.signal)
      .then((items) => {
        if (!ctrl.signal.aborted) setExtra(items.map((m) => m.name));
      })
      .catch(() => {
        if (!ctrl.signal.aborted) setExtra(null);
      });
    return () => ctrl.abort();
  }, [id, from, to]);
  const choices = [...new Set([...plot.choices, ...(extra ?? []), ...(metric ? [metric] : [])])];
  const visible = choices.filter((k) =>
    (label(k) + " " + k).toLowerCase().includes(search.trim().toLowerCase()),
  );
  const comparison = second !== metric && choices.includes(second) ? second : "";
  return (
    <>
      <div className="dc-scope" data-compare={!!comparison}>
        <section className="dc-panel">
          <div className="dc-inline">
            <h3>
              {r.metrics} · {visible.length}
            </h3>
            <i />
            <Clear
              enabled={!!search || !!second}
              onClick={() => {
                setSearch("");
                setSecond("");
              }}
            />
          </div>
          <small>
            {r.last} · {data.latest ? date(data.latest.timestamp) : "—"}
          </small>
          <input
            type="search"
            placeholder={r.searchMetrics}
            aria-label={r.searchMetrics}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          <label>
            {r.compare}{" "}
            <select value={comparison} onChange={(e) => setSecond(e.target.value)}>
              <option value="">{r.single}</option>
              {choices
                .filter((k) => k !== metric)
                .map((k) => (
                  <option key={k} value={k}>
                    {label(k)} {unit(k)}
                  </option>
                ))}
            </select>
          </label>
          {extra === null && <small>{r.metricFailure}</small>}
          <div className="dc-picker">
            {visible.map((k) => {
              const m = data.metrics.find((v) => v.key === k);
              return (
                <button title={k} key={k} aria-pressed={k === metric} onClick={() => setMetric(k)}>
                  {label(k)}
                  <b>
                    {m ? fmt(m.value) : "—"} {unit(k)}
                  </b>
                </button>
              );
            })}
            {!visible.length && <p>{r.noMatches}</p>}
          </div>
        </section>
        <Plot {...plot} choices={choices} detailed comparison={comparison} />
      </div>
      <section className="dc-panel">
        <h3>
          {r.inPeriod} · {data.open ? plot.events.length : "—"}
        </h3>
        <div className="dc-inline">
          {plot.events.map((a) => (
            <button key={a.id} onClick={() => plot.inspect(a)}>
              {date(a.createdAt)} · {a.title}
            </button>
          ))}
        </div>
      </section>
      <FieldList data={data} />
    </>
  );
}
