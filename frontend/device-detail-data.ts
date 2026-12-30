import { useCallback, useEffect, useState } from "react";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import {
  getTelemetryExportPage,
  getTelemetryEnvelope,
  type ChartPoint,
  type TelemetryRangeSummary,
} from "./src/telemetry/telemetryApi";
import type { WindowRange } from "./device-card-tools";

export type Sample = ChartPoint & { at: number };
const exportPageSize = 1000,
  pagesPerBatch = 4;
type Cursor = { stamp: string; source?: string };
export type Batch = { rows: Sample[]; cursor?: Cursor };
const retainedWindows = 6;
export const iso = (at: number) => new Date(at).toISOString();
export function useSamples(
  id: string,
  metric: string,
  range: WindowRange,
  cache: Map<string, Batch>,
  scope: string,
  pageBudget = pagesPerBatch,
) {
  const [cached] = useState(() => cache.get(scope));
  const [limited, limit] = useState(false);
  const [pending, setPending] = useState(!cached),
    [failed, setFailed] = useState(false);
  const [batch, save] = useState<Batch>(cached ?? { rows: [] });
  const [request, run] = useState<Batch | undefined>(cached ? undefined : { rows: [] });
  useEffect(() => {
    if (!request) return;
    const previous = request;
    const ctrl = new AbortController();
    async function read() {
      const rows = [...previous.rows];
      let cursor = previous.cursor;
      for (let i = 0; i < pageBudget; i++) {
        const page = await getTelemetryExportPage(
          id,
          metric,
          iso(range.from),
          iso(range.to),
          cursor?.stamp,
          ctrl.signal,
          cursor?.source,
          exportPageSize,
        );
        if (ctrl.signal.aborted) return;
        if (page.deviceId !== id || page.metric !== metric || page.points.length > exportPageSize)
          throw Error();
        for (const point of page.points) {
          const at = Date.parse(point.timestamp);
          if (
            !Number.isFinite(at) ||
            !Number.isFinite(point.value) ||
            at < range.from ||
            at > range.to
          )
            throw Error();
          rows.push({ ...point, at });
        }
        if (
          page.nextCursor &&
          cursor?.stamp === page.nextCursor &&
          cursor?.source === (page.nextCursorSourceId ?? undefined)
        )
          throw Error();
        cursor = page.nextCursor
          ? { stamp: page.nextCursor, source: page.nextCursorSourceId ?? undefined }
          : undefined;
        const next = { rows: [...rows].sort((a, b) => a.at - b.at), cursor };
        if (!cache.has(scope) && cache.size >= retainedWindows)
          cache.delete(Array.from(cache.keys())[0]);
        cache.set(scope, next);
        save(next);
        if (!cursor) break;
      }
    }
    read()
      .catch((error) => {
        if (!ctrl.signal.aborted) {
          limit(error instanceof ApiError && error.status === HttpStatus.TOO_MANY_REQUESTS);
          setFailed(true);
        }
      })
      .finally(() => {
        if (!ctrl.signal.aborted) setPending(false);
      });
    return () => ctrl.abort();
  }, [request, id, metric, range.from, range.to, cache, scope, pageBudget]);
  return {
    ...batch,
    pending,
    failed,
    limited,
    load: useCallback(() => {
      setFailed(false);
      setPending(true);
      run({ ...batch });
    }, [batch]),
  };
}
const gapMultiplier = 3,
  fallbackCadenceMs = 300000;
export function groupSamples(rows: Sample[]) {
  const groups = new Map<string, Sample[]>();
  for (const row of rows) {
    const source = row.sourceId ?? "";
    if (!groups.has(source)) groups.set(source, []);
    groups.get(source)!.push(row);
  }
  return Array.from(groups, ([source, points]) => {
    const deltas = points
      .slice(1)
      .map((p, i) => p.at - points[i].at)
      .filter((d) => d > 0)
      .sort((a, b) => a - b);
    const median = deltas[Math.floor((deltas.length - 1) / 2)] ?? fallbackCadenceMs;
    const limit = median * gapMultiplier;
    return { source, points, limit, gaps: deltas.filter((d) => d > limit).length };
  });
}
export function useSummaries(id: string, choices: string[], range: WindowRange) {
  const [values, set] = useState<Record<string, TelemetryRangeSummary | null>>({});
  const keys = Array.from(new Set(choices));
  const signature = JSON.stringify(keys);
  useEffect(() => {
    const ctrl = new AbortController();
    set({});
    async function read() {
      for (const key of keys) {
        if (ctrl.signal.aborted) return;
        const summary = await getTelemetryEnvelope(
          id,
          key,
          iso(range.from),
          iso(range.to),
          ctrl.signal,
        )
          .then((d) => d.summary ?? null)
          .catch(() => null);
        if (!ctrl.signal.aborted) set((old) => ({ ...old, [key]: summary }));
      }
    }
    void read();
    return () => ctrl.abort();
  }, [id, signature, range.from, range.to]);
  return values;
}
