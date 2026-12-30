import { Clear, Csv, Dates, inDates } from "./device-card-tools";
import { AlertResponseSeverity as Severity } from "./src/alerts/alertsApi";
import { z } from "zod";
import { useState, useEffect, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { ArrowUpRight, ChevronRight } from "lucide-react";
import { AlertResponseStatus as Status, type AlertResponse } from "./src/alerts/alertsApi";
import { getDeviceRecommendations } from "./src/analytics/analyticsApi";
import { listSensors, getAnalyticsConfig } from "./src/devices/devicesApi";
import { MaintenanceStatus } from "./src/maintenance/maintenanceContract";
import { Tab } from "./devices-review-model";
import { critical, date, alertsFor, ExtraTab, type Snapshot } from "./device-card-model";
import { Prediction, LocationWidget } from "./device-card-evidence";
import { FieldList } from "./device-card-telemetry";
import { Simulation } from "./device-card-simulation";
import r from "./device-card.ru.json";
import t from "./device-card-tabs.ru.json";
import common from "./devices-review.ru.json";

export type Section = Tab | ExtraTab;
const operations = {
  [Tab.Telemetry]: r.openTools,
  [Tab.Analytics]: t.deepAnalysis,
  [Tab.Configuration]: t.sourceTools,
  [Tab.Alerts]: t.manageAlerts,
  [Tab.Maintenance]: t.manageWork,
  [ExtraTab.Movement]: t.movementTools,
  [ExtraTab.Simulation]: t.manageSimulation,
};
export function NativeTools({ section }: { section: Section }) {
  return (
    <Link className="dc-action" title={t.nativeHelp} to={"?tab=" + section}>
      {operations[section]}
      <ArrowUpRight />
    </Link>
  );
}

function Incidents({ data, inspect }: { data: Snapshot; inspect: (item: AlertResponse) => void }) {
  const [status, setStatus] = useState<Status>(Status.OPEN),
    [level, setLevel] = useState<Severity>(),
    [start, setStart] = useState(""),
    [end, setEnd] = useState(""),
    [recent, setRecent] = useState(false),
    [text, setText] = useState("");
  const [closed, setClosed] = useState<AlertResponse[] | null>();
  const id = data.device.id;
  useEffect(() => {
    if (status !== Status.RESOLVED || closed !== undefined) return;
    const ctrl = new AbortController();
    alertsFor(id, status, ctrl.signal)
      .then((items) => {
        if (!ctrl.signal.aborted) setClosed(items);
      })
      .catch(() => {
        if (!ctrl.signal.aborted) setClosed(null);
      });
    return () => ctrl.abort();
  }, [id, status, closed]);
  const lists = {
    [Status.OPEN]: data.open,
    [Status.ACKNOWLEDGED]: data.ack,
    [Status.RESOLVED]: closed,
  };
  const rows = lists[status]?.filter(
    (a) =>
      (!level || a.severity === level) &&
      inDates(a.createdAt, start, end) &&
      (a.title + " " + a.description).toLowerCase().includes(text.trim().toLowerCase()),
  );
  const filtered = !!(level || start || end || text);
  const head = [t.severity, t.name, r.when, t.state];
  if (recent) rows?.sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <div className="dc-seg">
          {Object.values(Status).map((s) => (
            <button key={s} aria-pressed={s === status} onClick={() => setStatus(s)}>
              {t.alertStates[s]} {lists[s]?.length}
            </button>
          ))}
        </div>
        <i />
        <input
          type="search"
          aria-label={t.search}
          placeholder={t.search}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <select
          aria-label={t.severity}
          value={level ?? ""}
          onChange={(e) => setLevel(z.nativeEnum(Severity).safeParse(e.target.value).data)}
        >
          <option value="">{t.allLevels}</option>
          {Object.values(Severity).map((v) => (
            <option key={v} value={v}>
              {r.severity[v]}
            </option>
          ))}
        </select>
        <button onClick={() => setRecent(!recent)} aria-pressed={recent}>
          {recent ? t.byDate : t.byPriority}
        </button>
      </div>
      <div className="dc-inline dc-filter">
        <strong>{t.rangeFilter}</strong>
        <Dates {...{ start, end, onStart: setStart, onEnd: setEnd }} />
        <Clear
          enabled={filtered || recent}
          onClick={() => {
            setText("");
            setStart("");
            setEnd("");
            setLevel(undefined);
            setRecent(false);
          }}
        />
        <i />
        <b>
          {t.shown} {rows?.length ?? "—"} {t.of} {lists[status]?.length ?? "—"}
        </b>
        <button
          className="dc-critical"
          aria-pressed={level === Severity.CRITICAL}
          onClick={() => setLevel(level === Severity.CRITICAL ? undefined : Severity.CRITICAL)}
        >
          {t.criticalCount} · {lists[status]?.filter(critical).length ?? "—"}
        </button>
        <Csv
          head={head}
          rows={
            rows?.map((a) => [
              r.severity[a.severity],
              a.title,
              date(a.createdAt),
              t.alertStates[a.status],
            ]) ?? []
          }
          name="alerts"
        />
      </div>
      <div className="dc-rows">
        {rows?.map((a) => (
          <button key={a.id} onClick={() => inspect(a)}>
            <span className={critical(a) ? "dc-red" : "dc-amber"}>{r.severity[a.severity]}</span>
            <b>{a.title}</b>
            <time>{date(a.createdAt)}</time>
            <ChevronRight />
          </button>
        ))}
      </div>
      {!rows?.length && (
        <p>
          {rows
            ? filtered
              ? r.noMatches
              : status === Status.RESOLVED
                ? t.noClosed
                : status === Status.ACKNOWLEDGED
                  ? t.noAck
                  : r.none
            : status === Status.RESOLVED && closed === undefined
              ? r.loading
              : r.unavailable}
        </p>
      )}
    </section>
  );
}
function Work({ data }: { data: Snapshot }) {
  const current = data.work
    ?.filter(
      (j) => j.status === MaintenanceStatus.ACTIVE || j.status === MaintenanceStatus.SCHEDULED,
    )
    .sort((a, b) => Date.parse(a.startAt) - Date.parse(b.startAt));
  const past = data.work
    ?.filter((j) => !current?.includes(j))
    .sort((a, b) => Date.parse(b.endAt) - Date.parse(a.endAt));
  const [archive, setArchive] = useState(!current?.length && !!past?.length);
  const [text, setText] = useState(""),
    [effects, setEffects] = useState(false),
    [state, setState] = useState<MaintenanceStatus>(),
    [start, setStart] = useState(""),
    [end, setEnd] = useState("");
  const source = archive ? past : current;
  const items = source?.filter(
    (j) =>
      (!effects || j.suppressAlerts || j.excludeFromAnalytics || j.excludeFromMl) &&
      (!state || j.status === state) &&
      inDates(j.startAt, "", end) &&
      inDates(j.endAt, start, "") &&
      [j.title, j.description, j.cancellationReason]
        .join(" ")
        .toLowerCase()
        .includes(text.trim().toLowerCase()),
  );
  const filtering = !!(text || effects || state || start || end);
  function reset() {
    setText("");
    setEffects(false);
    setState(undefined);
    setStart("");
    setEnd("");
  }

  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <div className="dc-seg">
          <button
            aria-pressed={!archive}
            onClick={() => {
              setArchive(false);
              reset();
            }}
          >
            {t.future} · {current?.length ?? "—"}
          </button>
          <button
            aria-pressed={archive}
            onClick={() => {
              setArchive(true);
              reset();
            }}
          >
            {t.past} · {past?.length ?? "—"}
          </button>
        </div>
        <i />
        <input
          type="search"
          aria-label={t.searchWork}
          placeholder={t.searchWork}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <select
          value={state ?? ""}
          aria-label={t.state}
          onChange={(e) => setState(z.nativeEnum(MaintenanceStatus).safeParse(e.target.value).data)}
        >
          <option value="">{t.allStates}</option>
          {(archive
            ? [MaintenanceStatus.FINISHED, MaintenanceStatus.CANCELLED]
            : [MaintenanceStatus.ACTIVE, MaintenanceStatus.SCHEDULED]
          ).map((v) => (
            <option key={v} value={v}>
              {t.workStates[v]}
            </option>
          ))}
        </select>
        <button aria-pressed={effects} onClick={() => setEffects(!effects)}>
          {t.effects}
        </button>
      </div>
      <div className="dc-inline dc-filter">
        <b>{t.window}</b>
        <Dates {...{ start, end, onStart: setStart, onEnd: setEnd }} />
        <Clear enabled={filtering} onClick={reset} />
        <i />
        <b>
          {t.shown} {items?.length ?? "—"} {t.of} {source?.length ?? "—"}
        </b>
        <Csv
          head={[t.name, t.state, t.started, t.ended, t.excluded]}
          rows={
            items?.map((v) => [
              v.title,
              t.workStates[v.status],
              date(v.startAt),
              date(v.endAt),
              [
                v.suppressAlerts && t.mute,
                v.excludeFromAnalytics && t.skipAnalytics,
                v.excludeFromMl && t.skipML,
              ]
                .filter(Boolean)
                .join(", "),
            ]) ?? []
          }
          name="maintenance"
        />
      </div>
      {items?.length ? (
        <div className="dc-scroll">
          <table>
            <thead>
              <tr>
                <th>{t.name}</th>
                <th>{t.state}</th>
                <th>{t.window}</th>
                <th>{t.excluded}</th>
              </tr>
            </thead>
            <tbody>
              {items.map((j) => (
                <tr key={j.id}>
                  <td>
                    <b>{j.title}</b>
                    <small>{j.description}</small>
                  </td>
                  <td>
                    {t.workStates[j.status]}
                    <small>{j.cancellationReason}</small>
                  </td>
                  <td>
                    {date(j.startAt)}
                    <small>{date(j.endAt)}</small>
                  </td>
                  <td>
                    {[
                      j.suppressAlerts && t.mute,
                      j.excludeFromAnalytics && t.skipAnalytics,
                      j.excludeFromMl && t.skipML,
                    ]
                      .filter(Boolean)
                      .join(" · ") || t.noExclusions}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p>
          {!data.work
            ? r.unavailable
            : filtering
              ? r.noMatches
              : archive
                ? t.noHistory
                : r.noUpcoming}
        </p>
      )}
    </section>
  );
}

function Configuration({ data }: { data: Snapshot }) {
  const [term, setTerm] = useState(""),
    [missing, setMissing] = useState(false);
  const sources = data.sources?.filter(
    (s) =>
      [s.externalId, s.protocol, s.sourceType]
        .join(" ")
        .toLowerCase()
        .includes(term.trim().toLowerCase()) &&
      (!missing || !data.fields?.some((f) => f.sourceId === s.externalId || f.sourceId === s.id)),
  );
  const [sensors, setSensors] = useState<Awaited<ReturnType<typeof listSensors>> | null>(),
    [enabled, setEnabled] = useState<boolean | null>();
  const id = data.device.id;
  useEffect(() => {
    let live = true;
    listSensors(id)
      .then((v) => {
        if (live) setSensors(v);
      })
      .catch(() => {
        if (live) setSensors(null);
      });
    getAnalyticsConfig(id)
      .then((v) => {
        if (live) setEnabled(v.enabled);
      })
      .catch(() => {
        if (live) setEnabled(null);
      });
    return () => {
      live = false;
    };
  }, [id]);
  return (
    <>
      <div className="dc-pair">
        <section className="dc-panel">
          <div className="dc-inline">
            <h3>
              {r.sources} · {sources?.length ?? "—"}
            </h3>
            <i />
            <input
              type="search"
              aria-label={t.sourceSearch}
              placeholder={t.sourceSearch}
              value={term}
              onChange={(e) => setTerm(e.target.value)}
            />
            <button
              disabled={!data.fields}
              aria-pressed={missing}
              onClick={() => setMissing(!missing)}
            >
              {t.onlyWithout}
            </button>
            <Clear
              enabled={!!term || missing}
              onClick={() => {
                setMissing(false);
                setTerm("");
              }}
            />
          </div>
          {!sources?.length && !!data.sources?.length && <p>{r.noMatches}</p>}
          <div className="dc-scroll">
            <table>
              <thead>
                <tr>
                  <th>{r.sourceFilter}</th>
                  <th>{t.type}</th>
                  <th>{t.protocol}</th>
                  <th>{r.observed}</th>
                </tr>
              </thead>
              <tbody>
                {sources?.map((s) => {
                  const field = data.fields
                    ?.filter((f) => f.sourceId === s.externalId || f.sourceId === s.id)
                    .sort((a, b) => Date.parse(b.recordedAt) - Date.parse(a.recordedAt))[0];
                  return (
                    <tr key={s.id}>
                      <td>
                        <b>{s.externalId}</b>
                      </td>
                      <td>{s.sourceType}</td>
                      <td>{s.protocol}</td>
                      <td>
                        {field ? date(field.recordedAt) : data.fields ? r.noFields : r.unavailable}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {!data.sources?.length && <p>{data.sources ? r.noSources : r.unavailable}</p>}
        </section>
        <section className="dc-panel">
          <h3>
            {common.tabs.analytics} ·{" "}
            {enabled === undefined
              ? r.loading
              : enabled === null
                ? r.unavailable
                : enabled
                  ? t.on
                  : t.off}
          </h3>
          <h3>
            {t.sensors} · {sensors?.length ?? "—"}
          </h3>
          {sensors?.map((s) => (
            <p key={s.id}>
              <b>{s.name}</b> · {s.type} {s.unit}
              <small>{s.metricMapping}</small>
            </p>
          ))}
          {!sensors?.length && (
            <p>
              {sensors === undefined ? r.loading : sensors === null ? r.unavailable : t.noSensors}
            </p>
          )}
        </section>
      </div>
      <FieldList data={data} />
    </>
  );
}

function Analytics({
  data,
  risk,
  diagnose,
}: {
  data: Snapshot;
  risk: ReactNode;
  diagnose: () => void;
}) {
  const [items, setItems] = useState<Awaited<ReturnType<typeof getDeviceRecommendations>> | null>();
  const id = data.device.id;
  useEffect(() => {
    let live = true;
    getDeviceRecommendations(id)
      .then((v) => {
        if (live) setItems(v);
      })
      .catch(() => {
        if (live) setItems(null);
      });
    return () => {
      live = false;
    };
  }, [id]);
  return (
    <div className="dc-pair dc-analysis">
      <div className="dc-stack">
        {risk}
        <section className="dc-panel">
          <h3>{t.analytics}</h3>
          {data.risk?.explanations?.length ? (
            data.risk.explanations.map((x, i) => <p key={i}>{x}</p>)
          ) : (
            <p>{data.risk === undefined ? r.unavailable : t.emptyEvidence}</p>
          )}
          <div className="dc-inline">
            <button onClick={diagnose}>
              {t.diagnose}
              <ChevronRight />
            </button>
          </div>
        </section>
      </div>
      <div className="dc-stack">
        <Prediction id={id} />
        <section className="dc-panel">
          <h3>{t.recommendations}</h3>
          {items?.length ? (
            items.map((v) => (
              <div key={v.id}>
                <b>{v.title}</b>
                <small>
                  {date(v.createdAt)} · {v.priority}
                </small>
                <p>{v.description}</p>
              </div>
            ))
          ) : (
            <p>
              {items === undefined
                ? r.loading
                : items === null
                  ? r.unavailable
                  : t.noRecommendations}
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

export function FixedPanel({
  section,
  historical,
  data,
  inspect,
  risk,
  diagnose,
}: {
  section: Section;
  historical: boolean;
  data: Snapshot;
  inspect: (a: AlertResponse) => void;
  risk: ReactNode;
  diagnose: () => void;
}) {
  switch (section) {
    case Tab.Alerts:
      return <Incidents data={data} inspect={inspect} />;
    case Tab.Maintenance:
      return <Work data={data} />;
    case Tab.Configuration:
      return <Configuration data={data} />;
    case Tab.Analytics:
      return <Analytics data={data} risk={risk} diagnose={diagnose} />;
    case ExtraTab.Simulation:
      return <Simulation data={data} />;
    case ExtraTab.Movement:
      return (
        <LocationWidget data={data} historical={historical} key={String(historical)} expanded />
      );
    case Tab.Telemetry:
      return null;
  }
}
