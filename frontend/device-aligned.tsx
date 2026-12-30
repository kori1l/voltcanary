import {
  useState,
  useMemo,
  useEffect,
  type Dispatch,
  type SetStateAction,
  type ComponentProps,
} from "react";
import { Trace, clock } from "./device-detail-chart";
import { type Batch, type Sample, groupSamples, useSamples } from "./device-detail-data";
import { fmt, label, unit } from "./device-card-model";
import type { PlotProps } from "./device-card-plot";
import type { WindowRange } from "./device-card-tools";
import l from "./device-detail.ru.json";
import r from "./device-card.ru.json";

export const comparisonLimit = 2,
  doorsMetric = "transport.doorsOpen";
const headingMetric = "headingDeg",
  directionMetric = "transport.direction";
export const canAverage = (metric: string) =>
  ![headingMetric, directionMetric, doorsMetric].includes(metric);
const comparisonParam = "compare",
  separator = ",",
  openValue = 1,
  closedValue = 0;
export function initialSignals(plot: PlotProps) {
  const requested =
    new URL(window.parent.location.href).searchParams.get(comparisonParam)?.split(separator) ??
    (plot.comparison ? [plot.comparison] : []);
  return Array.from(new Set(requested))
    .filter((k) => k !== plot.metric && plot.choices.includes(k))
    .slice(0, comparisonLimit);
}
export function displaySample(metric: string, p: Sample) {
  if (metric === doorsMetric) {
    if (p.value === openValue) return l.opened;
    if (p.value === closedValue) return l.closed;
  }
  return fmt(p.value);
}
export const matchKey = (p: Sample) => JSON.stringify([p.timestamp, p.sourceId]);
type Groups = ReturnType<typeof groupSamples>;
export function lastDoorOpening(groups: Groups) {
  let last: Sample | undefined;
  for (const g of groups) {
    if (!g.source) continue;
    g.points.forEach((p, i) => {
      const prev = g.points[i - 1];
      if (
        prev?.value === closedValue &&
        p.value === openValue &&
        p.at > prev.at &&
        p.at - prev.at <= g.limit &&
        (!last || p.at > last.at)
      )
        last = p;
    });
  }
  return last;
}
export type SignalData = {
  groups: Groups;
  index: Map<string, Sample>;
  error?: string;
  pending: boolean;
  more: boolean;
  load: () => void;
};
type LoaderProps = {
  metric: string;
  id: string;
  range: WindowRange;
  source?: string;
  cache: Map<string, Batch>;
  updateSignals: Dispatch<SetStateAction<Map<string, SignalData>>>;
};
export function ExtraSignal({ metric, id, range, source, cache, updateSignals }: LoaderProps) {
  const { rows, cursor, pending, failed, limited, load } = useSamples(
    id,
    metric,
    range,
    cache,
    JSON.stringify([metric, range]),
  );
  const samples = useMemo(() => {
    const filtered = rows.filter((p) => source === undefined || (p.sourceId ?? "") === source);
    const index = new Map<string, Sample>();
    for (const p of filtered) if (p.sourceId) index.set(matchKey(p), p);
    return { index, groups: groupSamples(filtered) };
  }, [rows, source]);
  useEffect(() => {
    updateSignals((old) =>
      new Map(old).set(metric, {
        ...samples,
        pending,
        more: !!cursor,
        error: failed ? (limited ? l.limited : l.failed) : undefined,
        load,
      }),
    );
    return () =>
      updateSignals((old) => {
        const next = new Map(old);
        next.delete(metric);
        return next;
      });
  }, [samples, metric, pending, cursor, failed, limited, updateSignals, load]);
  return null;
}
type AlignedProps = ComponentProps<typeof Trace> & {
  metric: string;
  aligned: { key: string; data?: SignalData }[];
};
export function AlignedCharts({
  metric,
  aligned,
  selected,
  pick,
  groups,
  guides,
  suffix,
  ...shared
}: AlignedProps) {
  const [hover, move] = useState<Sample>();
  const active = hover ?? selected;
  const main = useMemo(
    () =>
      new Map(
        groups.flatMap((g) =>
          g.points.filter((p) => !!p.sourceId).map((p) => [matchKey(p), p] as const),
        ),
      ),
    [groups],
  );
  const lanes = [
    {
      key: metric,
      data: { groups, index: main, pending: false, more: false, error: undefined, load: undefined },
    },
    ...aligned,
  ];
  return (
    <div className="da-stack" onPointerLeave={() => move(undefined)}>
      {lanes.map(({ key, data }, i) => {
        const point =
          active &&
          (data?.groups.some((g) => g.points.includes(active))
            ? active
            : data?.index.get(matchKey(active)));
        const suffixText = i ? unit(key) : suffix;
        return (
          <div className="da-lane" key={key}>
            <div className="da-name">
              <strong>
                {label(key)} {suffixText}
              </strong>
              {active ? (
                <>
                  <b>{point ? displaySample(key, point) + " " + suffixText : l.noPair}</b>
                  <small>{clock(active.at)}</small>
                </>
              ) : (
                <small>{i ? l.aligned : l.mainSeries}</small>
              )}
              {data?.error && <small role="alert">{data.error}</small>}
              {data?.more && <small>{l.part}</small>}
              {(data?.error || data?.more) && (
                <button disabled={data.pending} onClick={data.load}>
                  {data.error ? l.retry : l.more}
                </button>
              )}
            </div>
            {data?.groups.length ? (
              <Trace
                {...shared}
                groups={data.groups}
                suffix={suffixText}
                guides={i ? [] : guides}
                selected={point}
                pick={pick}
                sync={{
                  move,
                  at: active?.at,
                  last: i === lanes.length - 1,
                  binary: key === doorsMetric,
                }}
              />
            ) : (
              <small>{!data || data.pending ? l.loading : r.noData}</small>
            )}
          </div>
        );
      })}
    </div>
  );
}
