import { CompareMovement } from "./device-compare";
import { positionsCsv } from "./src/vehicles/monitoringModel";
import { download } from "./device-card-tools";
import { Download } from "lucide-react";
import { useState, useEffect } from "react";

import { ArrowUpRight, BrainCircuit, MapPin } from "lucide-react";
import { getLatestPrediction } from "./src/analytics/analyticsApi";
import { MlModelFamily } from "./src/analytics/mlModelContract";
import { hasInferenceEvidence, PredictionStatus } from "./src/analytics/predictionContract";
import { predictionStatusLabel } from "./src/features/ml-settings/model/predictionPresentation";
import { VehicleMap } from "./src/vehicles/VehicleMap";
import { getPositionEvidence, type PositionEvidence } from "./src/vehicles/positionApi";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";

import { fmt, date, type Snapshot, Span, durations } from "./device-card-model";
import t from "./device-card-tabs.ru.json";
import r from "./device-card.ru.json";

const scoreScale = 100;
const percent = new Intl.NumberFormat("ru", { style: "percent", maximumFractionDigits: 2 });
export function Prediction({
  id,
  onOpen,
  detailed = false,
}: {
  id: string;
  onOpen?: () => void;
  detailed?: boolean;
}) {
  const [result, setResult] = useState<Awaited<ReturnType<typeof getLatestPrediction>> | null>();
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true;
    getLatestPrediction(id)
      .then((p) => {
        if (active) setResult(p);
      })
      .catch((e) => {
        if (!active) return;
        setFailed(!(e instanceof ApiError && e.status === HttpStatus.NOT_FOUND));
        setResult(null);
      });
    return () => {
      active = false;
    };
  }, [id]);
  const score =
    result?.modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    result.predictionStatus === PredictionStatus.TRAINED_MODEL &&
    !result.shadowPrediction
      ? result.failureRiskScore
      : null;
  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <BrainCircuit />
        <h3>{r.blocks.prediction}</h3>
      </div>
      {result ? (
        <>
          <small>
            {date(result.createdAt)} · {predictionStatusLabel(result.predictionStatus)}
          </small>
          {score != null && score >= 0 && score <= 1 ? (
            <div className="dc-inline">
              <h2>{percent.format(score)}</h2>
              {result.failureHorizonDays != null && (
                <span>
                  {r.horizon} · {result.failureHorizonDays}
                </span>
              )}
            </div>
          ) : (
            <p>{r.noFailure}</p>
          )}
          {detailed && hasInferenceEvidence(result.predictionStatus) && (
            <div className="dc-estimates">
              {[
                { title: t.anomalyScore, value: result.anomalyScore, percentage: false },
                { title: t.degradation, value: result.degradationScore, percentage: false },
                { title: t.confidence, value: result.confidence, percentage: true },
              ].map(({ title, value, percentage }) =>
                typeof value === "number" && value >= 0 && value <= 1 ? (
                  <div key={title} title={percentage ? t.confidenceHint : undefined}>
                    <span>{title}</span>
                    <meter aria-label={title} min={0} max={1} value={value} />
                    <b>
                      {percentage
                        ? percent.format(value)
                        : fmt(value * scoreScale) + " / " + scoreScale}
                    </b>
                  </div>
                ) : null,
              )}
            </div>
          )}
          <details>
            <summary>{t.modelDetails}</summary>
            <small>
              {result.modelName} · {result.modelVersion}
            </small>
            {detailed && (
              <>
                <small>{t.confidenceHint}</small>
                {!!result.riskDrivers?.length && (
                  <>
                    <h3>{t.drivers}</h3>
                    {result.riskDrivers.map((v) => (
                      <div key={v.feature} className="dc-inline">
                        <b>{v.feature}</b>
                        <i />
                        <small>
                          {t.contribution} · {fmt(v.contribution)}
                        </small>
                      </div>
                    ))}
                  </>
                )}
              </>
            )}
          </details>
        </>
      ) : (
        <p>{failed ? r.unavailable : result === null ? r.noPrediction : r.loading}</p>
      )}
      {onOpen && (
        <div className="dc-inline">
          <button onClick={onOpen}>
            {r.reviewRisk}
            <ArrowUpRight />
          </button>
        </div>
      )}
    </section>
  );
}

export function LocationWidget({
  data,
  historical,
  expanded = false,
  onOpen,
}: {
  data: Snapshot;
  historical: boolean;
  expanded?: boolean;
  onOpen?: () => void;
}) {
  const [follow, setFollow] = useState(false);
  const [span, setSpan] = useState(Span.Hour);
  const choices = data.sources ?? [];
  const [source, setSource] = useState(choices.length === 1 ? choices[0].externalId : "");
  const [evidence, setEvidence] = useState<PositionEvidence | null>();
  const end =
    historical && data.latest ? Math.min(Date.parse(data.latest.timestamp), data.now) : data.now;
  useEffect(() => {
    if (!source || !Number.isFinite(end)) return;
    const ctrl = new AbortController();
    getPositionEvidence(
      data.device.id,
      source,
      new Date(end - durations[span]).toISOString(),
      new Date(end).toISOString(),
      ctrl.signal,
    )
      .then((res) => {
        if (!ctrl.signal.aborted) setEvidence(res);
      })
      .catch(() => {
        if (!ctrl.signal.aborted) setEvidence(null);
      });
    return () => ctrl.abort();
  }, [source, data.device.id, end, span]);
  const point = evidence?.latest.position;
  return (
    <section className="dc-panel dc-location" data-expanded={expanded}>
      <div className="dc-inline">
        <MapPin />
        <h3>{r.blocks.map}</h3>
        <small>{historical ? r.history : r.now}</small>
        <i />
        {expanded && source && (
          <CompareMovement
            data={data}
            source={source}
            range={{ from: end - durations[span], to: end }}
          />
        )}
        {expanded && (
          <div className="dc-seg" aria-label={t.range}>
            {[Span.Hour, Span.Six, Span.Day].map((v) => (
              <button
                key={v}
                aria-pressed={span === v}
                onClick={() => {
                  if (v !== span) {
                    setEvidence(undefined);
                    setSpan(v);
                  }
                }}
              >
                {r.periods[v]}
              </button>
            ))}
          </div>
        )}
        <select
          aria-label={r.gps}
          value={source}
          onChange={(ev) => {
            setEvidence(undefined);
            setSource(ev.target.value);
          }}
        >
          <option value="">{r.gps}</option>
          {choices.map((s) => (
            <option key={s.id} value={s.externalId}>
              {s.externalId}
            </option>
          ))}
        </select>
      </div>
      {point && evidence ? (
        <>
          {expanded && (
            <div className="dc-inline">
              <b>
                {t.route} · {point.transport?.routeShortName ?? point.transport?.routeId ?? "—"}
              </b>
              <span>
                {t.destination} · {point.transport?.destination ?? "—"}
              </span>
              <span>
                {t.trackCount} · {evidence.history.returnedCount}
              </span>
              <small>
                {date(evidence.history.from)} — {date(evidence.history.to)}
              </small>
            </div>
          )}
          <small>
            {t.lastPosition} · {date(point.recordedAt)} · {point.latitude}, {point.longitude}
          </small>
          {!evidence.history.returnedCount && <p>{t.noRoute}</p>}
          {expanded && (
            <div className="dc-inline">
              <div className="dc-seg">
                <button aria-pressed={!follow} onClick={() => setFollow(false)}>
                  {t.fit}
                </button>
                <button aria-pressed={follow} onClick={() => setFollow(true)}>
                  {t.follow}
                </button>
              </div>
              <i />
              <button
                disabled={!evidence.history.points.length}
                onClick={() => download(positionsCsv(evidence.history.points), "route.csv")}
              >
                <Download />
                {t.routeCsv}
              </button>
            </div>
          )}
          <VehicleMap
            initialFollow={follow}
            key={JSON.stringify([source, follow, span])}
            compact={!expanded}
            showDetails={false}
            showNotices={false}
            evidence={evidence}
          />
          {evidence.history.truncated && <small>{r.partialRoute}</small>}
        </>
      ) : (
        <p>
          {!data.sources || evidence === null
            ? r.unavailable
            : !choices.length
              ? r.noSources
              : !source
                ? r.gps
                : evidence
                  ? r.noPosition
                  : r.loading}
        </p>
      )}
      {!point && expanded && evidence !== undefined && <p>{t.noGps}</p>}
      {onOpen && (
        <div className="dc-inline">
          <button onClick={onOpen}>
            {r.movement}
            <ArrowUpRight />
          </button>
        </div>
      )}
    </section>
  );
}
