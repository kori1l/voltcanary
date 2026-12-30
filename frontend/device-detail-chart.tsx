import { useState, useRef, useEffect, type PointerEvent } from "react";
import { fmt } from "./device-card-model";
import type { WindowRange } from "./device-card-tools";
import { type Sample, groupSamples } from "./device-detail-data";
import l from "./device-detail.ru.json";
import periodText from "./device-periods.ru.json";
export const colors = ["#484aca", "#008578", "#b95320", "#994ba8", "#387399"];
const gridSteps = 4,
  left = 78,
  right = 24,
  top = 28,
  bottom = 34,
  defaultWidth = 1100,
  defaultHeight = 380,
  paddingRatio = 0.09,
  dragPixels = 6,
  dotRadius = 3,
  selectedRadius = 5,
  maxDots = 1800,
  labelOffset = 10,
  markerRadius = 7,
  lineWidth = 2,
  guideWidth = 1.5;
const ticks = Array.from({ length: gridSteps + 1 }, (_, i) => i / gridSteps);
export const clock = (at: number) => new Date(at).toLocaleTimeString("ru");
export type Guide = { name: string; value: number; color: string };
type Props = {
  devices?: { at?: number; names: string[]; binary: boolean };
  comparison?: { offset: number; binary: boolean };
  sync?: { move: (p?: Sample) => void; at?: number; last: boolean; binary: boolean };
  groups: ReturnType<typeof groupSamples>;
  range: WindowRange;
  guides: Guide[];
  markers: { at: number; title: string; open: () => void }[];
  work: WindowRange[];
  dots: boolean;
  selected?: Sample;
  pick: (p: Sample) => void;
  zoom: (range: WindowRange) => void;
  suffix: string;
};
export function Trace({
  devices,
  comparison,
  groups,
  range,
  guides,
  markers,
  work,
  dots,
  selected,
  pick,
  zoom,
  suffix,
  sync,
}: Props) {
  const ref = useRef<SVGSVGElement>(null);
  const [{ width, height }, resize] = useState({ width: defaultWidth, height: defaultHeight });
  useEffect(() => {
    const obs = new ResizeObserver(([e]) => resize(e.contentRect));
    obs.observe(ref.current!);
    return () => obs.disconnect();
  }, []);
  const [start, setStart] = useState<number>(),
    [hover, move] = useState<number>();
  const rows = groups.flatMap((g) => g.points);
  let min = Infinity,
    max = -Infinity;
  for (const p of [...rows, ...guides]) {
    min = Math.min(min, p.value);
    max = Math.max(max, p.value);
  }
  const binary = devices?.binary || sync?.binary || comparison?.binary;
  if (binary) {
    min = 0;
    max = 1;
  }
  const pad = binary ? 0 : (max - min || Math.abs(max) || 1) * paddingRatio;
  const floor = min === 0 ? 0 : min - pad;
  const extent = max + pad - floor;
  const inset = sync ? markerRadius + 1 : top;
  const footer = sync && !sync.last ? inset : bottom;
  const { from, to } = range,
    w = width - left - right,
    h = Math.max(1, height - inset - footer);
  const x = (at: number) => left + (w * (at - from)) / (to - from),
    y = (v: number) => inset + (h * (max + pad - v)) / extent;
  const pointer = (e: PointerEvent<SVGSVGElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    return (
      from +
      (to - from) *
        Math.min(1, Math.max(0, (((e.clientX - rect.left) * width) / rect.width - left) / w))
    );
  };
  const nearest = (at: number) =>
    rows.reduce((a, b) => (Math.abs(a.at - at) <= Math.abs(b.at - at) ? a : b));
  const [hit, setHit] = useState<Sample>();
  const hitTest = (e: PointerEvent<SVGSVGElement>, at: number) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const py = ((e.clientY - rect.top) * height) / rect.height;
    const distance = (p: Sample) => Math.hypot(x(p.at) - x(at), y(p.value) - py);
    return rows.reduce((a, b) => (distance(a) <= distance(b) ? a : b));
  };
  const active =
    sync || hover === undefined ? selected : comparison || devices ? hit : nearest(hover);
  const crosshair = sync ? sync.at : (devices?.at ?? active?.at);

  const axisTime = (at: number) =>
    new Date(from).toDateString() === new Date(to).toDateString()
      ? clock(at)
      : new Date(at).toLocaleString("ru", {
          day: "numeric",
          month: "short",
          hour: "2-digit",
          minute: "2-digit",
        });
  return (
    <div className="dd-trace">
      {!sync && (
        <div className="dc-inline dd-readout">
          {active ? (
            <>
              <span>
                {devices
                  ? devices.names[groups.findIndex((g) => g.points.includes(active))]
                  : comparison
                    ? active.at === Date.parse(active.timestamp)
                      ? periodText.main
                      : periodText.before
                    : l.sameTime}
              </span>
              <b>
                {comparison ? new Date(active.timestamp).toLocaleString("ru") : axisTime(active.at)}{" "}
                · {fmt(active.value)} {suffix}
              </b>
              <small>{active.sourceId ?? l.missing}</small>
            </>
          ) : (
            <small>{l.hint}</small>
          )}
        </div>
      )}
      <svg
        aria-label={l.range}
        ref={ref}
        viewBox={`0 0 ${width} ${height}`}
        onPointerDown={(e) => {
          e.currentTarget.setPointerCapture(e.pointerId);
          setStart(pointer(e));
        }}
        onPointerMove={(e) => {
          const at = pointer(e);
          move(at);
          if (comparison || devices) setHit(hitTest(e, at));
          sync?.move(nearest(at));
        }}
        onPointerCancel={() => setStart(undefined)}
        onPointerLeave={() => {
          move(undefined);
          sync?.move(undefined);
        }}
        onPointerUp={(e) => {
          if (start === undefined) return;
          const at = pointer(e);
          setStart(undefined);
          move(undefined);
          if (Math.abs(x(at) - x(start)) >= dragPixels)
            zoom({ from: Math.floor(Math.min(at, start)), to: Math.ceil(Math.max(at, start)) });
          else if (comparison || devices) {
            pick(hitTest(e, at));
          } else pick(nearest(at));
        }}
      >
        {(sync || binary ? [0, 1] : ticks).map((f) => (
          <g key={f}>
            <line
              x1={left}
              x2={width - right}
              y1={inset + h * f}
              y2={inset + h * f}
              stroke="#dfe6f1"
            />
            <text
              x={left - labelOffset}
              y={inset + h * f}
              dominantBaseline="middle"
              textAnchor="end"
            >
              {binary ? (f === 0 ? l.opened : l.closed) : fmt(max + pad - extent * f)}
            </text>
          </g>
        ))}
        {(!sync || sync.last) &&
          ticks.map((f) => (
            <text
              key={f}
              x={left + w * f}
              y={height - labelOffset}
              textAnchor={f === 0 ? "start" : f === 1 ? "end" : "middle"}
            >
              {axisTime(from + f * (to - from))}
            </text>
          ))}
        {work.map((v, i) => (
          <rect
            key={i}
            x={x(Math.max(from, v.from))}
            y={inset}
            width={x(Math.min(to, v.to)) - x(Math.max(from, v.from))}
            height={h}
            fill="#cbe6e5"
            opacity=".6"
          />
        ))}
        {guides.map((g, i) => (
          <line
            key={i}
            x1={left}
            x2={width - right}
            y1={y(g.value)}
            y2={y(g.value)}
            stroke={g.color}
            strokeDasharray="7 5"
            strokeWidth={guideWidth}
          >
            <title>{g.name}</title>
          </line>
        ))}
        {groups.map(({ points, limit, source }, i) => {
          const color = colors[i % colors.length];
          const joins = (j: number) =>
            !!source &&
            j > 0 &&
            j < points.length &&
            points[j].at > points[j - 1].at &&
            points[j].at - points[j - 1].at <= limit;
          return (
            <g key={JSON.stringify([source, i])} fill={color}>
              <path
                fill="none"
                stroke={color}
                strokeDasharray={comparison && i ? "7 4" : undefined}
                strokeWidth={lineWidth}
                d={points
                  .map((p, j) =>
                    binary && joins(j)
                      ? "H" + x(p.at) + "V" + y(p.value)
                      : (joins(j) ? "L" : "M") + x(p.at) + "," + y(p.value),
                  )
                  .join(" ")}
              />
              {points.map(
                (p, j) =>
                  ((dots && rows.length <= maxDots) || (!joins(j) && !joins(j + 1))) && (
                    <circle key={j} cx={x(p.at)} cy={y(p.value)} r={dotRadius} />
                  ),
              )}
            </g>
          );
        })}
        {markers.map((m, i) => (
          <g
            key={i}
            className="dd-marker"
            onPointerDown={(e) => e.stopPropagation()}
            onClick={m.open}
          >
            <title>{m.title}</title>
            <line
              x1={x(m.at)}
              x2={x(m.at)}
              y1={inset}
              y2={inset + h}
              stroke="#c57510"
              strokeDasharray="4 3"
            />
            <circle cx={x(m.at)} cy={inset} r={markerRadius} fill="#c57510" />
          </g>
        ))}
        {crosshair !== undefined && (
          <g pointerEvents="none">
            <line x1={x(crosshair)} x2={x(crosshair)} y1={inset} y2={inset + h} stroke="#617287" />
            {active && (
              <circle
                cx={x(active.at)}
                cy={y(active.value)}
                r={selectedRadius}
                fill="#222675"
                stroke="white"
              />
            )}
          </g>
        )}
        {start !== undefined && hover !== undefined && (
          <rect
            x={x(Math.min(start, hover))}
            width={Math.abs(x(start) - x(hover))}
            y={inset}
            height={h}
            fill="#5154ca"
            opacity=".15"
          />
        )}
      </svg>
    </div>
  );
}
