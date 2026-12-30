import { dayMs } from "./devices-review-model";
import { durations, Span } from "./device-card-model";
import type { Sample } from "./device-detail-data";
export enum HeatPeriod {
  Week = "week",
  Fortnight = "fortnight",
  Month = "month",
}
export enum Measure {
  Mean = "mean",
  Peak = "peak",
  Count = "count",
  Coverage = "coverage",
}
const fortnightDays = 14,
  fourWeekDays = 28,
  weekDays = 7,
  mondayOffset = weekDays - 1;
export const widths = {
  [HeatPeriod.Week]: durations[Span.Week],
  [HeatPeriod.Fortnight]: fortnightDays * dayMs,
  [HeatPeriod.Month]: fourWeekDays * dayMs,
};
export const hoursPerDay = dayMs / durations[Span.Hour],
  cellCount = weekDays * hoursPerDay;
export const hours = Array.from({ length: hoursPerDay }, (_, i) => i);
export const cellId = (day: number, hour: number) => day * hoursPerDay + hour;
type Hour = { from: number; points: Sample[]; mean: number; peak: number };
export type Cell = { id: number; dates: Hour[]; count: number; mean: number; peak: number };
export function valueOf(c: Cell, mode: Measure) {
  switch (mode) {
    case Measure.Coverage:
      return c.dates.length;
    case Measure.Mean:
      return c.mean;
    case Measure.Peak:
      return c.peak;
    case Measure.Count:
      return c.count;
  }
}
export function heatSources(rows: Sample[], end: number) {
  const all = new Map<string, Map<number, Map<number, Sample[]>>>();
  for (const p of rows) {
    if (!p.sourceId || p.at >= end) continue;
    const source = p.sourceId,
      d = new Date(p.at);
    const id = cellId((d.getDay() + mondayOffset) % weekDays, d.getHours());
    const from = d.setMinutes(0, 0, 0);
    if (!all.has(source)) all.set(source, new Map());
    const cells = all.get(source)!;
    if (!cells.has(id)) cells.set(id, new Map());
    const dates = cells.get(id)!;
    if (!dates.has(from)) dates.set(from, []);
    dates.get(from)!.push(p);
  }
  return Array.from(all, ([source, buckets]) => {
    const cells = new Map<number, Cell>();
    let observed = 0,
      repeated = 0;
    for (const [id, bucket] of buckets) {
      const dates = Array.from(bucket, ([from, points]) => ({
        from,
        points,
        mean: points.reduce((s, p) => s + p.value, 0) / points.length,
        peak: points.reduce((m, p) => Math.max(m, p.value), -Infinity),
      })).sort((a, b) => b.from - a.from);
      observed += dates.length;
      if (dates.length > 1) repeated++;
      cells.set(id, {
        id,
        dates,
        count: dates.reduce((s, h) => s + h.points.length, 0),
        mean: dates.reduce((s, h) => s + h.mean, 0) / dates.length,
        peak: Math.max(...dates.map((h) => h.peak)),
      });
    }
    return { source, cells, observed, repeated };
  }).sort((a, b) => b.observed - a.observed);
}
