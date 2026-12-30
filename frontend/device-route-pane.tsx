import { positionAt } from "./device-route-time";
import { useEffect, useRef, useState } from "react";
import { Play, Pause, Scan } from "lucide-react";
import type { Map as LibreMap } from "maplibre-gl";
import workerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url";
import {
  getPositionEvidence,
  type PositionHistory,
  type PositionPoint,
} from "./src/vehicles/positionApi";
import { positionSegments } from "./src/vehicles/positionGeometry";
import { clock, colors } from "./device-detail-chart";
import { iso } from "./device-detail-data";
import { vehicleCode } from "./device-card-model";
import type { WindowRange } from "./device-card-tools";
import t from "./device-compare.ru.json";

const tickMs = 200,
  rates = [1, 10, 30, 60],
  defaultRate = 30,
  mapPadding = 38,
  maxFitZoom = 16,
  fallbackWidth = 1010,
  fallbackHeight = 340,
  halfTurn = 180,
  markerRadius = 12;
type Item = { id: string; name: string; type: string };
type Tracks = Record<string, PositionHistory | null>;
type Group = { source: string };
function trackKey(id: string, source: string) {
  return JSON.stringify([id, source]);
}
function TrackLoader({
  id,
  source,
  range,
  save,
}: {
  id: string;
  source: string;
  range: WindowRange;
  save: React.Dispatch<React.SetStateAction<Tracks>>;
}) {
  useEffect(() => {
    const ctrl = new AbortController();
    const key = trackKey(id, source);
    const store = (history: PositionHistory | null) => {
      if (!ctrl.signal.aborted) save((prev) => ({ ...prev, [key]: history }));
    };
    getPositionEvidence(id, source, iso(range.from), iso(range.to), ctrl.signal)
      .then(({ history }) => {
        if (history.deviceId !== id || history.sourceId !== source) throw Error();
        store({
          ...history,
          points: history.points
            .filter(
              (p) => Date.parse(p.recordedAt) >= range.from && Date.parse(p.recordedAt) <= range.to,
            )
            .sort((a, b) => Date.parse(a.recordedAt) - Date.parse(b.recordedAt)),
        });
      })
      .catch(() => store(null));
    return () => ctrl.abort();
  }, [id, source, range, save]);
  return null;
}
type Path = {
  name: string;
  color: string;
  history?: PositionHistory | null;
  point?: PositionPoint;
};
export function RoutePane({
  items,
  groups,
  range,
  at,
  seek,
}: {
  items: Item[];
  groups: Group[];
  range: WindowRange;
  at: number;
  seek: (v: number) => void;
}) {
  const [tracks, save] = useState<Tracks>({}),
    [playing, play] = useState(false),
    [rate, speed] = useState(defaultRate);
  const seekRef = useRef(seek);
  seekRef.current = seek;
  useEffect(() => {
    if (!playing) return;
    if (at >= range.to) {
      play(false);
      return;
    }
    const timer = window.setTimeout(
      () => seekRef.current(Math.min(range.to, at + rate * tickMs)),
      tickMs,
    );
    return () => window.clearTimeout(timer);
  }, [playing, at, range.to, rate]);
  const paths = items.map((d, i) => {
    const history = tracks[trackKey(d.id, groups[i].source)];
    return {
      name: d.name,
      color: colors[i],
      history,
      point: positionAt(history?.points ?? [], at),
    };
  });
  return (
    <>
      {items.map((d, i) =>
        d.type === vehicleCode && groups[i].source ? (
          <TrackLoader
            key={trackKey(d.id, groups[i].source)}
            id={d.id}
            source={groups[i].source}
            range={range}
            save={save}
          />
        ) : null,
      )}
      <div className="cmp-geo">
        <RouteMap paths={paths} />
        <div className="cmp-positions">
          <small>{t.guide}</small>
          {paths.map(({ name, color, history, point }, i) => (
            <div key={items[i].id} style={{ borderColor: color }}>
              <strong>{name}</strong>
              {point ? (
                <>
                  <span>
                    {t.gps} · {clock(Date.parse(point.recordedAt))}
                  </span>
                  <small>
                    {t.track} {point.transport?.routeShortName ?? "—"} ·{" "}
                    {point.transport?.destination ?? "—"}
                  </small>
                </>
              ) : (
                <small>
                  {items[i].type !== vehicleCode
                    ? t.noGps
                    : !groups[i].source
                      ? t.nosource
                      : history === null
                        ? t.failed
                        : history === undefined
                          ? t.loading
                          : t.missing}
                </small>
              )}
              {history?.truncated && <small>{t.partial}</small>}
            </div>
          ))}
        </div>
      </div>
      <div className="dc-inline cmp-play">
        <button
          className="dc-primary"
          aria-label={playing ? t.pause : t.play}
          title={playing ? t.pause : t.play}
          onClick={() => {
            if (!playing && at >= range.to) seek(range.from);
            play(!playing);
          }}
        >
          {playing ? <Pause /> : <Play />}
        </button>
        <strong>{clock(at)}</strong>
        <input
          type="range"
          min={range.from}
          max={range.to}
          aria-label={t.time}
          aria-valuetext={clock(at)}
          value={at}
          onChange={(e) => {
            play(false);
            seek(e.target.valueAsNumber);
          }}
        />
        <select aria-label={t.rate} value={rate} onChange={(e) => speed(Number(e.target.value))}>
          {rates.map((n) => (
            <option key={n} value={n}>
              {n}×
            </option>
          ))}
        </select>
      </div>
    </>
  );
}
function RouteMap({ paths }: { paths: Path[] }) {
  const root = useRef<HTMLDivElement>(null);
  const [map, set] = useState<LibreMap>(),
    [, draw] = useState(0);
  const [failed, fail] = useState(false);
  useEffect(() => {
    let disposed = false,
      instance: LibreMap | undefined;
    void import("maplibre-gl")
      .then((lib) => {
        if (disposed || !root.current) return;
        lib.setWorkerUrl(workerUrl);
        instance = new lib.Map({
          container: root.current,
          style:
            import.meta.env.VITE_MAP_STYLE_URL || "https://tiles.openfreemap.org/styles/bright",
          attributionControl: false,
        });
        instance.addControl(new lib.AttributionControl({ compact: true }));
        instance.addControl(new lib.NavigationControl({ showCompass: false }), "bottom-right");
        instance.on("load", () => {
          if (!disposed) {
            set(instance);
            fail(false);
          }
        });
        instance.on("error", () => {
          if (!disposed && !instance?.isStyleLoaded()) fail(true);
        });
        instance.on("move", () => draw((v) => v + 1));
      })
      .catch(() => {
        if (!disposed) fail(true);
      });
    return () => {
      disposed = true;
      instance?.remove();
    };
  }, []);
  const points = paths.flatMap((p) => p.history?.points ?? []);
  const lons = points.map((p) => p.longitude),
    lats = points.map((p) => p.latitude);
  const west = Math.min(...lons),
    east = Math.max(...lons),
    south = Math.min(...lats),
    north = Math.max(...lats);
  const fit = () => {
    if (points.length)
      map?.fitBounds(
        [
          [west, south],
          [east, north],
        ],
        { padding: mapPadding, maxZoom: maxFitZoom, duration: 0 },
      );
  };
  useEffect(fit, [west, east, south, north, map]);
  const mid = (north + south) / 2,
    midLon = (west + east) / 2,
    cos = Math.cos((mid * Math.PI) / halfTurn);
  const scale = Math.min(
    (fallbackWidth - 2 * mapPadding) / ((east - west) * cos || Number.EPSILON),
    (fallbackHeight - 2 * mapPadding) / (north - south || Number.EPSILON),
  );
  function project(lon: number, lat: number) {
    return map
      ? map.project([lon, lat])
      : {
          x: fallbackWidth / 2 + (lon - midLon) * cos * scale,
          y: fallbackHeight / 2 - (lat - mid) * scale,
        };
  }
  return (
    <div className="cmp-map">
      <div ref={root} />
      <svg
        aria-label={t.routes}
        viewBox={map ? undefined : `0 0 ${fallbackWidth} ${fallbackHeight}`}
      >
        {paths.map(({ color, history }, i) => (
          <g key={i} fill="none" strokeLinejoin="round" strokeLinecap="round">
            {positionSegments(history?.points ?? []).map((line, k) => {
              const coords = line
                .map(([lon, lat]) => {
                  const { x, y } = project(lon, lat);
                  return x + "," + y;
                })
                .join(" ");
              return (
                <g key={k}>
                  <polyline points={coords} stroke="white" strokeWidth={6} />
                  <polyline points={coords} stroke={color} strokeWidth={3.5} />
                </g>
              );
            })}
          </g>
        ))}
        {paths.map(({ point, color, name }, i) => {
          if (!point) return null;
          const { x, y } = project(point.longitude, point.latitude);
          return (
            <g key={i} transform={`translate(${x} ${y})`}>
              <title>{name}</title>
              <circle r={markerRadius} fill={color} stroke="white" strokeWidth={3} />
              <circle r={4} fill="white" />
            </g>
          );
        })}
      </svg>
      {map ? (
        <button onClick={fit} title={t.fit}>
          <Scan />
          {t.fit}
        </button>
      ) : (
        <small>{failed ? t.scheme : t.loading}</small>
      )}
    </div>
  );
}
