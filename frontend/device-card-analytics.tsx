import { useState, useEffect, type ReactNode } from "react";
import { Activity, ArrowUpRight, ScanLine } from "lucide-react";
import {
  getDeviceAnomalies,
  getDeviceBaseline,
  getDeviceRecommendations,
  type BaselineResponse,
  type AnomalyResponse,
  type RecommendationResponse,
} from "./src/analytics/analyticsApi";
import { type Snapshot, date, fmt, label, unit, durations, Span } from "./device-card-model";
import { Plot, type PlotProps } from "./device-card-plot";
import { SignalSummary } from "./device-detail";
import { Prediction } from "./device-card-evidence";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import r from "./device-card.ru.json";
import t from "./device-card-tabs.ru.json";

function Profile({ base, plot }: { base?: BaselineResponse | null; plot: PlotProps }) {
  const suffix = base ? unit(base.metric) : "";
  return (
    <section className="dc-panel dc-profile">
      <div className="dc-inline">
        <Activity />
        <h3>{t.baseline}</h3>
      </div>
      {base && base.sampleCount > 0 ? (
        <>
          <b>
            {label(base.metric)} {suffix}
          </b>
          <small>
            {date(base.calculatedAt)} · {r.points} {base.sampleCount}
          </small>
          <div className="dc-base-grid">
            {[
              [t.mean, fmt(base.mean)],
              [t.median, fmt(base.median)],
              [t.p90, fmt(base.p90)],
              [t.limits, fmt(base.min) + " – " + fmt(base.max)],
            ].map(([name, value]) => (
              <div key={name}>
                <small>{name}</small>
                <b>{value}</b>
              </div>
            ))}
          </div>
          {base.metric !== plot.metric ? (
            <>
              <small>{t.profileDifferent}</small>
              <button onClick={() => plot.setMetric(base.metric)}>
                {t.useProfile}
                <ArrowUpRight />
              </button>
            </>
          ) : (
            <small>{t.profileHint}</small>
          )}
        </>
      ) : (
        <p>{base === undefined ? r.loading : base === null ? r.unavailable : t.noProfile}</p>
      )}
    </section>
  );
}
export function Analytics({
  data,
  risk,
  diagnose,
  plot,
  telemetry,
}: {
  data: Snapshot;
  risk: ReactNode;
  diagnose: () => void;
  plot: PlotProps;
  telemetry: () => void;
}) {
  const id = data.device.id;
  const [base, setBase] = useState<BaselineResponse | null>(),
    [events, setEvents] = useState<AnomalyResponse[] | null>(),
    [items, setItems] = useState<RecommendationResponse[] | null>();
  const [noProfile, setNoProfile] = useState(false),
    [kind, setKind] = useState(""),
    [within, setWithin] = useState(false),
    [selectedId, select] = useState<AnomalyResponse["id"]>();
  useEffect(() => {
    let live = true;
    getDeviceBaseline(id)
      .then((v) => {
        if (live) setBase(v);
      })
      .catch((e) => {
        if (live) {
          setNoProfile(e instanceof ApiError && e.status === HttpStatus.NOT_FOUND);
          setBase(null);
        }
      });
    getDeviceAnomalies(id)
      .then((v) => {
        if (live) setEvents(v);
      })
      .catch(() => {
        if (live) setEvents(null);
      });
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
  const inPeriod = (a: AnomalyResponse) =>
    Date.parse(a.detectedAt) >= plot.from && Date.parse(a.detectedAt) < plot.to;
  const visible = events?.filter((a) => (!kind || a.type === kind) && (!within || inPeriod(a)));
  const selected = visible?.find((a) => a.id === selectedId && inPeriod(a));
  const focusAt = selected ? Date.parse(selected.detectedAt) : undefined;
  const choices = [...new Set([...plot.choices, ...(base?.metric ? [base.metric] : [])])];
  const name = (key: string) => Object.entries(t.alertLabels).find(([k]) => k === key)?.[1] ?? key;
  return (
    <>
      <div className="dc-analytic-top">
        {risk}
        <Prediction id={id} detailed />
        {noProfile ? (
          <section className="dc-panel">
            <h3>{t.baseline}</h3>
            <p>{t.noProfile}</p>
          </section>
        ) : (
          <Profile base={base} plot={plot} />
        )}
      </div>
      <div className="dc-analytic-main">
        <div className="dc-stack">
          <Plot
            {...plot}
            choices={choices}
            detailed
            baseline={base ?? undefined}
            focusAt={focusAt}
            onExpand={telemetry}
          />
          <section className="dc-panel">
            <SignalSummary plot={{ ...plot, choices }} range={plot} select={plot.setMetric} />
          </section>
          <section className="dc-panel">
            <div className="dc-inline">
              <h3>{t.analytics}</h3>
              <i />
              <button onClick={diagnose}>{t.diagnose}</button>
            </div>
            {data.risk?.explanations?.length ? (
              data.risk.explanations.map((v, i) => <p key={i}>{v}</p>)
            ) : (
              <p>{data.risk === undefined ? r.unavailable : t.emptyEvidence}</p>
            )}
          </section>
        </div>
        <div className="dc-stack">
          <section className="dc-panel">
            <div className="dc-inline">
              <ScanLine />
              <h3>
                {t.activeAnomalies} · {visible?.length ?? "—"}
              </h3>
            </div>
            {events?.length ? (
              <>
                <div className="dc-inline">
                  <select
                    aria-label={t.allTypesAnomaly}
                    value={kind}
                    onChange={(e) => setKind(e.target.value)}
                  >
                    <option value="">{t.allTypesAnomaly}</option>
                    {[...new Set(events.map((a) => a.type))].map((k) => (
                      <option key={k} value={k}>
                        {name(k)}
                      </option>
                    ))}
                  </select>
                  <button aria-pressed={within} onClick={() => setWithin(!within)}>
                    {t.inRange}
                  </button>
                </div>
                <small>{t.anomalyHint}</small>
                <div className="dc-anomalies">
                  {visible?.map((a) => (
                    <button
                      key={a.id}
                      aria-pressed={a.id === selected?.id}
                      onClick={() => {
                        const center = Date.parse(a.detectedAt),
                          half = durations[Span.Hour] / 2;
                        select(a.id);
                        plot.setRange({ from: center - half, to: center + half });
                      }}
                    >
                      <span>
                        <b>{name(a.type)}</b>
                        <small>{date(a.detectedAt)}</small>
                      </span>
                      <span>
                        {Object.entries({ ...r.severity, ...t.anomalySeverity }).find(
                          ([key]) => key === a.severity,
                        )?.[1] ?? a.severity}
                      </span>
                      <ArrowUpRight />
                    </button>
                  ))}
                </div>
                {!visible?.length && <p>{t.noPeriod}</p>}
                {selected && (
                  <div className="dc-selected">
                    <b>
                      {t.detection} · {date(selected.detectedAt)}
                    </b>
                    <p>{selected.description}</p>
                    <small>{t.sourceNote}</small>
                  </div>
                )}
              </>
            ) : (
              <p>
                {events === undefined ? r.loading : events === null ? r.unavailable : t.noAnomalies}
              </p>
            )}
          </section>
          <section className="dc-panel">
            <h3>{t.recommendations}</h3>
            {items?.length ? (
              items.map((v) => (
                <details key={v.id} open={v === items[0]}>
                  <summary>{v.title}</summary>
                  <small>
                    {date(v.createdAt)} · {v.priority}
                  </small>
                  <p>{v.description}</p>
                </details>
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
    </>
  );
}
