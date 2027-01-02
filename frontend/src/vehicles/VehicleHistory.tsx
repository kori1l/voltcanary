import { codeLabel } from "../shared/codeLabel";
import { PositionFreshness } from "./positionFreshnessContract";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useMemo, useRef, useState, useEffectEvent } from "react";
import { recordedPositions, type VehicleTarget } from "./monitoringApi";
import {
  monitoringEvents,
  observedTrips,
  positionsCsv,
  type MonitoringSettings,
} from "./monitoringModel";
import { VehicleMap } from "./VehicleMap";
import type { PositionPoint, PositionEvidence } from "./positionApi";
const localTime = (date: Date) =>
  new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 19);
export function VehicleHistory({
  target,
  settings,
}: {
  target: VehicleTarget;
  settings: MonitoringSettings;
}) {
  const { t } = useTranslation();
  const [from, setFrom] = useState(() => localTime(new Date(Date.now() - 6 * 3600000))),
    [to, setTo] = useState(() => localTime(new Date()));
  const [points, setPoints] = useState<PositionPoint[]>([]),
    [truncated, setTruncated] = useState(false),
    [loading, setLoading] = useState(false),
    [progress, setProgress] = useState(0),
    [error, setError] = useState<string | null>(null);
  const [index, setIndex] = useState(0),
    [playing, setPlaying] = useState(false),
    [speed, setSpeed] = useState(5);
  const flight = useRef<AbortController | null>(null),
    playhead = useRef(0);
  useEffect(() => () => flight.current?.abort(), []);
  const selectedTime = useEffectEvent(() => Date.parse(points[index].recordedAt));
  useEffect(() => {
    if (!playing || !points.length) return;
    let last = performance.now();
    playhead.current = selectedTime();
    const timer = setInterval(() => {
      const now = performance.now();
      if (document.hidden) {
        setPlaying(false);
        return;
      }
      playhead.current += (now - last) * speed;
      last = now;
      let low = 0,
        high = points.length - 1;
      while (low < high) {
        const mid = Math.ceil((low + high) / 2);
        if (Date.parse(points[mid].recordedAt) <= playhead.current) low = mid;
        else high = mid - 1;
      }
      setIndex(low);
      if (low === points.length - 1) setPlaying(false);
    }, 200);
    return () => clearInterval(timer);
  }, [playing, speed, points]);
  async function load() {
    flight.current?.abort();
    const controller = new AbortController();
    flight.current = controller;
    setLoading(true);
    setError(null);
    setPlaying(false);
    setProgress(0);
    try {
      const start = new Date(from),
        end = new Date(to);
      if (
        !Number.isFinite(start.getTime()) ||
        !Number.isFinite(end.getTime()) ||
        start >= end ||
        end.getTime() - start.getTime() > 31 * 86400000
      )
        throw new Error(t("vehicles.selectAPositivePeriodOfAtMost31Days"));
      const result = await recordedPositions(
        target,
        start.toISOString(),
        end.toISOString(),
        controller.signal,
        setProgress,
      );
      if (!controller.signal.aborted) {
        setPoints(result.points);
        setTruncated(result.truncated);
        setIndex(0);
      }
    } catch (err) {
      if (!controller.signal.aborted)
        setError(err instanceof Error ? err.message : t("features.historyUnavailable"));
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }
  const trips = useMemo(
    () => observedTrips(points, settings.idleMinutes),
    [points, settings.idleMinutes],
  );
  const events = useMemo(() => monitoringEvents(points, settings), [points, settings]);
  const point = points[index];
  const evidence: PositionEvidence | null = point
    ? {
        latest: {
          ...target,
          asOf: point.recordedAt,
          freshness: PositionFreshness.FRESH,
          position: point,
        },
        history: {
          ...target,
          from: points[0].recordedAt,
          to: point.recordedAt,
          points: points.slice(Math.max(0, index - 999), index + 1),
          returnedCount: Math.min(index + 1, 1000),
          truncated: index >= 1000,
        },
      }
    : null;
  const seek = (value: number) => {
    setPlaying(false);
    setIndex(value);
  };
  function exportCsv() {
    const url = URL.createObjectURL(
      new Blob([positionsCsv(points)], { type: "text/csv;charset=utf-8" }),
    );
    const link = document.createElement("a");
    link.href = url;
    link.download = "vehicle-recordings.csv";
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
  return (
    <section className="vehicle-history">
      <div className="action-row">
        {[1, 6, 24].map((hours) => (
          <button
            type="button"
            className="ghost-button"
            key={hours}
            onClick={() => {
              setFrom(localTime(new Date(Date.now() - hours * 3600000)));
              setTo(localTime(new Date()));
            }}
          >
            <Trans i18nKey="vehicles.lastH" values={{ value0: hours }} />
          </button>
        ))}
      </div>
      <div className="vehicle-movement-controls">
        <label>
          {t("devices.from")}{" "}
          <input
            type="datetime-local"
            step="1"
            value={from}
            onChange={(event) => setFrom(event.target.value)}
          />
        </label>
        <label>
          {t("devices.to")}{" "}
          <input
            type="datetime-local"
            step="1"
            value={to}
            onChange={(event) => setTo(event.target.value)}
          />
        </label>
        <button
          type="button"
          className="primary-button"
          onClick={() => void load()}
          disabled={loading}
        >
          {t("vehicles.loadRecordings")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!points.length}
          onClick={exportCsv}
        >
          {t("devices.exportCsv")}
        </button>
      </div>
      {loading ? (
        <p role="status">
          <Trans i18nKey="vehicles.loadingRecordedPoints2" values={{ value0: progress }} />
        </p>
      ) : null}
      {error ? (
        <p role="alert">
          {error} {points.length ? t("vehicles.previousLoadedHistoryRetained") : ""}
        </p>
      ) : null}
      {truncated ? (
        <p role="status">
          {t("vehicles.first20000SamplesLoadedNarrowTheRangeForCompleteCoverage")}
        </p>
      ) : null}
      {!points.length && !loading ? (
        <p>{t("vehicles.selectAPeriodAndLoadAcceptedGpsRecordings")}</p>
      ) : null}
      {point ? (
        <>
          <div className="action-row">
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                if (index === points.length - 1) setIndex(0);
                setPlaying((value) => !value);
              }}
            >
              {playing ? t("vehicles.pause") : t("vehicles.play")}
            </button>
            <label>
              {t("vehicles.playbackSpeed")}{" "}
              <select value={speed} onChange={(event) => setSpeed(Number(event.target.value))}>
                <option value={1}>1×</option>
                <option value={5}>5×</option>
                <option value={20}>20×</option>
              </select>
            </label>
            <span>
              <Trans
                i18nKey="vehicles.recordedSamples2"
                values={{ value0: index + 1, value1: points.length }}
              />
            </span>
          </div>
          <label className="vehicle-playback">
            {t("vehicles.recordedTime")}{" "}
            <input
              aria-label={t("vehicles.recordedTime")}
              type="range"
              min={0}
              max={points.length - 1}
              value={index}
              onChange={(event) => seek(Number(event.target.value))}
            />
          </label>
          <VehicleMap evidence={evidence} />
        </>
      ) : null}
      <h3>{t("vehicles.observedTrips")}</h3>
      <p>{t("vehicles.distanceFromRecordedGpsIncompleteTripsMayStartEndOutside")}</p>
      <div className="table-scroll">
        <table>
          <thead>
            <tr>
              <th>{t("vehicles.startEnd")}</th>
              <th>{t("vehicles.distance")}</th>
              <th>{t("devices.duration")}</th>
              <th>{t("vehicles.averageMax")}</th>
              <th>{t("features.coverage")}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {trips.map((trip) => (
              <tr key={points[trip.startIndex].recordedAt}>
                <td>
                  {new Date(points[trip.startIndex].recordedAt).toLocaleString(
                    i18n.resolvedLanguage,
                  )}
                  <br />
                  {new Date(points[trip.endIndex].recordedAt).toLocaleTimeString(
                    i18n.resolvedLanguage,
                  )}
                </td>
                <td>
                  <Trans i18nKey="vehicles.km2" values={{ value0: trip.distanceKm.toFixed(2) }} />
                </td>
                <td>
                  <Trans
                    i18nKey="vehicles.min"
                    values={{ value0: Math.round(trip.elapsedSeconds / 60) }}
                  />
                </td>
                <td>
                  <Trans
                    i18nKey="vehicles.kmH2"
                    values={{
                      value0: trip.averageSpeedKmh.toFixed(1),
                      value1: trip.maxSpeedKmh?.toFixed(1) ?? "—",
                    }}
                  />
                </td>
                <td>{trip.incomplete ? t("vehicles.incomplete") : t("features.observed")}</td>
                <td>
                  <button onClick={() => seek(trip.startIndex)}>{t("vehicles.viewTrip")}</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <h3>{t("vehicles.observedEvents")}</h3>
      <p>{t("vehicles.computedFromLoadedSamplesAndCurrentZonesLimitsGapsHave")}</p>
      <ul className="vehicle-events">
        {events
          .slice(-500)
          .reverse()
          .map((event) => (
            <li key={`${event.recordedAt}:${event.type}:${event.zoneId ?? ""}`}>
              <button type="button" className="ghost-button" onClick={() => seek(event.pointIndex)}>
                {new Date(event.recordedAt).toLocaleString(i18n.resolvedLanguage)} ·{" "}
                {codeLabel(event.type)} · {event.label}
              </button>
            </li>
          ))}
      </ul>
      {events.length > 500 ? <p>{t("vehicles.latest500EventsShown")}</p> : null}
    </section>
  );
}
