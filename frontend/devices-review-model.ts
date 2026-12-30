import { useEffect, useState, useRef } from "react";
import { z } from "zod";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import { listDevices, listLocations, DeviceStatus, type Device } from "./src/devices/devicesApi";
import { locationLabel } from "./src/devices/deviceInventoryPresentation";
import { getLatestTelemetry, type LatestTelemetry } from "./src/telemetry/telemetryApi";
import { getDeviceRisk } from "./src/analytics/analyticsApi";
import {
  getAlertSummary,
  AlertResponseStatus,
  AlertResponseSeverity,
} from "./src/alerts/alertsApi";
import { listMaintenanceOperations } from "./src/maintenance/maintenanceApi";
import {
  listDashboards,
  getDashboard,
  DashboardMetadataStatus,
  type DashboardMetadata,
} from "./src/dashboards/dashboardsApi";
import ru from "./devices-review.ru.json";
export function typeName(code: string) {
  return Object.entries(ru.types).find(([key]) => key === code)?.[1] ?? code;
}

export enum View {
  Current = "current",
  Cards = "cards",
  Table = "table",
  Split = "split",
}
export enum Scene {
  Fleet = "fleet",
  Small = "small",
  Issues = "issues",
  Empty = "empty",
  Denied = "denied",
  Error = "error",
}
export enum Quick {
  All = "all",
  Attention = "attention",
  Critical = "critical",
  Offline = "offline",
  Old = "old",
  Missing = "missing",
  Risk = "risk",
  Work = "work",
  Unknown = "unknown",
}
export enum Sort {
  Priority = "priority",
  Name = "name",
  Place = "place",
  Latest = "latest",
  Alerts = "alerts",
  Risk = "risk",
  Added = "added",
}
export enum Level {
  Low = "LOW",
  Medium = "MEDIUM",
  High = "HIGH",
  Critical = "CRITICAL",
}
export enum Fresh {
  Recent = "recent",
  Old = "old",
  Absent = "absent",
  Failed = "failed",
  Pending = "pending",
  Clock = "clock",
}
export enum Tab {
  Telemetry = "telemetry",
  Analytics = "analytics",
  Alerts = "alerts",
  Maintenance = "maintenance",
  Configuration = "configuration",
}
export enum Interval {
  Off = "off",
  Minute = "minute",
  Five = "five",
}
export enum Load {
  Loading,
  Ready,
  Denied,
  Error,
}
export const minuteMs = 60000,
  freshnessMs = 5 * minuteMs,
  dayMs = 1440 * minuteMs;
export const smallSize = 6;
export const pageSize = 100;
const concurrency = 3,
  weekDays = 7,
  publishMs = 300;
const firstBatch = 24,
  backgroundPairMs = 380,
  searchDelayMs = 350;
const pause = (ms: number) => new Promise<void>((resolve) => window.setTimeout(resolve, ms));
export const offlineReview = import.meta.env.VITE_REVIEW_OFFLINE === true;
export function useDeviceSearch(q: string) {
  const [result, setResult] = useState<{ query: string; ids: Set<string> | null }>();
  useEffect(() => {
    if (!q || offlineReview) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      pages((offset) => listDevices({ search: q, limit: pageSize, offset }, controller.signal))
        .then((items) => {
          if (!controller.signal.aborted)
            setResult({ query: q, ids: new Set(items.map((d) => d.id)) });
        })
        .catch(() => {
          if (!controller.signal.aborted) setResult({ query: q, ids: null });
        });
    }, searchDelayMs);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [q]);
  return q && result?.query === q ? result.ids : undefined;
}
const levelSchema = z.nativeEnum(Level);
export const stamp = (ts: string | number) =>
  new Date(ts).toLocaleString("ru", {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });
export async function pages<T>(fetchPage: (offset: number) => Promise<T[]>) {
  const all: T[] = [];
  for (;;) {
    const page = await fetchPage(all.length);
    all.push(...page);
    if (page.length < pageSize) return all;
  }
}
async function read<T>(promise: Promise<T>) {
  try {
    return await promise;
  } catch (error) {
    if (error instanceof ApiError && error.status === HttpStatus.TOO_MANY_REQUESTS) throw error;
    return error instanceof ApiError && error.status === HttpStatus.NOT_FOUND ? null : undefined;
  }
}
async function signals(id: string, signal: AbortSignal) {
  if (offlineReview) return demoSignals(id);
  const [latest, risk] = await Promise.all([
    read(getLatestTelemetry(id, signal)),
    read(getDeviceRisk(id, signal)),
  ]);
  const level = levelSchema.safeParse(risk?.level);
  return {
    latest,
    risk: risk && level.success ? { ...risk, level: level.data } : risk === null ? null : undefined,
  };
}
type Signals = Awaited<ReturnType<typeof signals>>;
function freshness(latest: LatestTelemetry | null | undefined, at: number) {
  if (latest === undefined) return Fresh.Failed;
  if (!latest || !Object.keys(latest.readings).length) return Fresh.Absent;
  const age = at - Date.parse(latest.timestamp);
  if (!Number.isFinite(age) || age < -minuteMs) return Fresh.Clock;
  return age < freshnessMs ? Fresh.Recent : Fresh.Old;
}
async function inventory(signal: AbortSignal) {
  const at = Date.now(),
    status = AlertResponseStatus.OPEN;
  if (offlineReview) return demoInventory(at);
  const [devices, places, open, critical, jobs] = await Promise.all([
    pages((offset) => listDevices({ offset, limit: pageSize }, signal)),
    pages((offset) => listLocations({ offset, limit: pageSize }, signal)).catch(() => null),
    getAlertSummary({ status }).catch(() => null),
    getAlertSummary({ status, severity: AlertResponseSeverity.CRITICAL }).catch(() => null),
    pages((offset) =>
      listMaintenanceOperations(
        {
          from: new Date(at).toISOString(),
          to: new Date(at + weekDays * dayMs).toISOString(),
          includeCancelled: false,
          offset,
          limit: pageSize,
        },
        signal,
      ),
    ).catch(() => null),
  ]);
  const locations = new Map(places?.map((p) => [p.id, locationLabel(p)]));
  const work = new Map<string, string>();
  for (const j of jobs?.sort((a, b) => a.startAt.localeCompare(b.startAt)) ?? [])
    for (const d of j.devices) if (!work.has(d.deviceId)) work.set(d.deviceId, j.startAt);
  const rows = devices.map((device: Device, index) => ({
    ...device,
    index,
    place: device.locationId ? (locations.get(device.locationId) ?? ru.unavailable) : ru.unassigned,
    alerts: open ? (open.byDevice[device.id] ?? 0) : null,
    critical: critical ? (critical.byDevice[device.id] ?? 0) : null,
    job: jobs ? (work.get(device.id) ?? null) : undefined,
  }));
  return {
    rows,
    locations,
    at,
    criticalUnavailable: !critical,
    workUnavailable: !jobs,
    partial: !open || !critical || !places || !jobs,
  };
}
const demoFleetSize = 20;
const offlinePump = 4;
const alertPump = 2;
const pumpPowerWatts = 120;
const demoPumpId = (index: number) => "MAGNA3-" + (index + 1);
function demoInventory(at: number) {
  const rows = Array.from({ length: demoFleetSize }, (_, index) => ({
    id: demoPumpId(index), index, name: demoPumpId(index), type: "pump",
    manufacturer: "Grundfos", model: "MAGNA3", locationId: null, place: ru.unassigned,
    status: index === offlinePump ? DeviceStatus.OFFLINE : DeviceStatus.ACTIVE,
    alerts: index === alertPump ? 1 : 0, critical: 0, job: null,
  }));
  return { rows, at, locations: new Map<string, string>(), criticalUnavailable: false,
    workUnavailable: false, partial: false };
}
function demoSignals(deviceId: string) {
  const latest: LatestTelemetry | null = deviceId === demoPumpId(offlinePump) ? null : {
    deviceId, timestamp: new Date(Date.now() - minuteMs).toISOString(),
    readings: { activePowerW: pumpPowerWatts },
  };
  return { latest, risk: null };
}
type Base = Awaited<ReturnType<typeof inventory>>;
function enrich(row: Base["rows"][number], at: number, data?: Signals) {
  const fresh = data ? freshness(data.latest, at) : Fresh.Pending;
  const high = data?.risk?.level === Level.Critical || data?.risk?.level === Level.High;
  const offline = row.status === DeviceStatus.OFFLINE;
  const missing = fresh === Fresh.Absent,
    old = fresh === Fresh.Old;
  const activeGap = row.status === DeviceStatus.ACTIVE && (missing || old || fresh === Fresh.Clock);
  const priority = [Boolean(row.critical), Boolean(row.alerts), offline, high, activeGap].findIndex(
    Boolean,
  );
  const flags = {
    [Quick.All]: true,
    [Quick.Attention]: priority >= 0,
    [Quick.Critical]: Boolean(row.critical),
    [Quick.Offline]: offline,
    [Quick.Old]: old,
    [Quick.Missing]: missing,
    [Quick.Risk]: high,
    [Quick.Work]: Boolean(row.job),
    [Quick.Unknown]:
      row.alerts === null ||
      row.critical === null ||
      row.job === undefined ||
      (!!data && (data.latest === undefined || data.risk === undefined)),
  };
  return { ...row, ...data, flags, fresh, priority: priority < 0 ? Infinity : priority };
}
export type Row = ReturnType<typeof enrich>;
export function compare(a: Row, b: Row, sort: Sort, reverse: boolean) {
  const direction = reverse ? -1 : 1;
  function numeric(left?: number | null, right?: number | null) {
    if (left == null || right == null) return Number(left == null) - Number(right == null);
    return (right - left) * direction;
  }
  switch (sort) {
    case Sort.Name:
      return a.name.localeCompare(b.name, "ru", { numeric: true }) * direction;
    case Sort.Place:
      return a.place.localeCompare(b.place, "ru") * direction;
    case Sort.Added:
      return numeric(a.index, b.index);
    case Sort.Latest:
      return numeric(
        a.latest && Date.parse(a.latest.timestamp),
        b.latest && Date.parse(b.latest.timestamp),
      );
    case Sort.Risk:
      return numeric(a.risk?.score, b.risk?.score);
    case Sort.Alerts:
      return numeric(a.alerts, b.alerts);
    case Sort.Priority:
      return (
        (a.priority - b.priority) * direction ||
        numeric(a.critical, b.critical) ||
        numeric(a.alerts, b.alerts)
      );
  }
}
export function sample(rows: Row[], scene: Scene) {
  if (scene === Scene.Small) return rows.slice(0, smallSize);
  if (scene === Scene.Issues) return rows.filter((r) => r.flags[Quick.Attention]);
  return scene === Scene.Fleet ? rows : [];
}
export function usePark(version: number, enabled: boolean, small: boolean) {
  const priority = useRef<string[]>([]);
  const [limited, setLimited] = useState(false);
  const [base, setBase] = useState<Base>();
  const [state, setState] = useState(Load.Loading);
  const [evidence, setEvidence] = useState(new Map<string, Signals>());
  useEffect(() => {
    if (!enabled) {
      setState(Load.Loading);
      return;
    }
    const controller = new AbortController(),
      signal = controller.signal;
    setState(Load.Loading);
    setLimited(false);
    const entries = new Map<string, Signals>();
    let last = 0;
    async function startInventory() {
      while (!signal.aborted) {
        if (document.hidden) {
          await pause(backgroundPairMs * concurrency);
          continue;
        }
        try {
          return await inventory(signal);
        } catch (error) {
          if (!(error instanceof ApiError && error.status === HttpStatus.TOO_MANY_REQUESTS))
            throw error;
          setLimited(true);
          await pause(minuteMs);
          if (!signal.aborted) setLimited(false);
        }
      }
      throw signal.reason;
    }
    startInventory()
      .then(async (result) => {
        if (signal.aborted) return;
        setEvidence(new Map());
        setBase(result);
        setState(Load.Ready);
        const queue = new Set(
          result.rows
            .slice(0, small ? smallSize : undefined)
            .sort(
              (a, b) => (b.critical ?? 0) - (a.critical ?? 0) || (b.alerts ?? 0) - (a.alerts ?? 0),
            )
            .map((d) => d.id),
        );
        async function worker() {
          while (!signal.aborted && queue.size) {
            if (document.hidden) {
              await pause(backgroundPairMs * concurrency);
              continue;
            }
            const id = priority.current.find((id) => queue.has(id)) ?? queue.values().next().value;
            if (!id) return;
            queue.delete(id);
            try {
              entries.set(id, await signals(id, signal));
            } catch {
              if (signal.aborted) return;
              queue.add(id);
              setLimited(true);
              await pause(minuteMs);
              if (!signal.aborted) setLimited(false);
              continue;
            }
            if (!signal.aborted && Date.now() - last >= publishMs) {
              setEvidence(new Map(entries));
              last = Date.now();
            }
            if (entries.size >= firstBatch) await pause(backgroundPairMs * concurrency);
          }
        }
        await Promise.all(Array.from({ length: concurrency }, worker));
        if (!signal.aborted) setEvidence(new Map(entries));
      })
      .catch((error) => {
        if (!signal.aborted)
          setState(
            error instanceof ApiError && error.status === HttpStatus.FORBIDDEN
              ? Load.Denied
              : Load.Error,
          );
      });
    return () => controller.abort();
  }, [version, enabled, small]);
  return {
    base,
    state,
    priority,
    limited,
    done: evidence.size,
    rows: base?.rows.map((row) => enrich(row, base.at, evidence.get(row.id))) ?? [],
  };
}
export async function linkedBoards(id: string, signal: AbortSignal) {
  const found: DashboardMetadata[] = [];
  if (offlineReview) return { found, partial: false };
  let cursor: string | undefined,
    partial = false;
  do {
    const page = await listDashboards(DashboardMetadataStatus.ACTIVE, cursor, signal);
    for (const board of page.items) {
      if (!board.publishedRevision) continue;
      const view = await getDashboard(board.id, signal).catch(() => null);
      if (!view?.definition) {
        partial = true;
        continue;
      }
      const def = view.definition;
      if (
        def.defaultContext.scope?.deviceIds?.includes(id) ||
        def.widgets.some((w) => w.binding?.deviceIds?.includes(id))
      )
        found.push(board);
    }
    cursor = page.hasNext ? (page.nextCursor ?? undefined) : undefined;
  } while (cursor);
  return { found, partial };
}
