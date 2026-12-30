import { z } from "zod";
import { ApiError, selectedOrganization } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import {
  getDevice,
  listLocations,
  listMaintenanceWindows,
  listDataSources,
} from "./src/devices/devicesApi";
import { locationLabel } from "./src/devices/deviceInventoryPresentation";
import { MaintenanceStatus } from "./src/maintenance/maintenanceContract";
import { getDeviceRisk } from "./src/analytics/analyticsApi";
import { getLatestTelemetry } from "./src/telemetry/telemetryApi";
import { getTelemetryFields } from "./src/telemetry/telemetryFieldsApi";
import { me } from "./src/auth/authApi";
import {
  AlertResponseSeverity as Severity,
  AlertResponseStatus as Status,
  listAlertPage,
  type AlertResponse,
} from "./src/alerts/alertsApi";
import { Fresh, Level, dayMs, freshnessMs, minuteMs } from "./devices-review-model";
import common from "./devices-review.ru.json";
import r from "./device-card.ru.json";

export enum CardView {
  Current = "current",
  Summary = "summary",
  Chart = "chart",
  Diagnosis = "diagnosis",
  Widgets = "widgets",
}
export enum Example {
  Fridge = "fridge",
  Tram = "tram",
}
export const examples = {
  [Example.Fridge]: "060ecbbc-09ec-4c66-a67c-242424ddee87",
  [Example.Tram]: "c2ec8681-c8dd-4a2f-b2e1-76d5db3c281f",
};
export enum Span {
  Hour = "hour",
  Six = "six",
  Day = "day",
  Week = "week",
}
export enum Anchor {
  Now = "now",
  Last = "last",
  Event = "event",
  Custom = "custom",
}
export enum Step {
  Data = "data",
  Alerts = "alerts",
  Risk = "risk",
  Work = "work",
}
export enum Block {
  Plot = "plot",
  Values = "values",
  Alarms = "alarms",
  Service = "service",
  Sources = "sources",
  Score = "score",
  Prediction = "prediction",
  Map = "map",
}
export enum ExtraTab {
  Simulation = "simulation",
  Movement = "movement",
}
export enum Popup {
  Settings,
  Actions,
  Metrics,
  Alert,
}
const hourMs = 60 * minuteMs,
  weekDays = 7,
  locationPageSize = 100,
  alertPageSize = 100;
export const durations = {
  [Span.Hour]: hourMs,
  [Span.Six]: 6 * hourMs,
  [Span.Day]: dayMs,
  [Span.Week]: weekDays * dayMs,
};
export const vehicleCode = "VEHICLE";
export function defaultBlocks(data: Snapshot) {
  const primary = [Block.Plot, Block.Alarms, Block.Values];
  return data.device.type === vehicleCode
    ? [...primary, Block.Map, Block.Prediction, Block.Service]
    : [...primary, Block.Service, Block.Prediction, Block.Sources];
}
export const readingLimit = 4;
export const speedMetric = "speedKmh";
export const preferred = [
  "temperatureC",
  speedMetric,
  "activePowerW",
  "transport.scheduleDeviationSeconds",
  "voltageV",
  "transport.accelerationMs2",
  "currentA",
  "headingDeg",
];
const levelSchema = z.nativeEnum(Level);
const formatter = new Intl.NumberFormat("ru", { maximumFractionDigits: 4 });
export const fmt = (v: number) => formatter.format(v);
export const date = (time: string | number) =>
  new Date(time).toLocaleString("ru", {
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
const translate = (dict: Record<string, string>, key: string) =>
  Object.prototype.hasOwnProperty.call(dict, key) ? dict[key] : undefined;
export const label = (key: string) => translate(r.labels, key) ?? key;
export const unit = (key: string) => translate(r.units, key) ?? "";
export const critical = (a: AlertResponse) => a.severity === Severity.CRITICAL;
async function optional<T>(p: Promise<T>) {
  try {
    return await p;
  } catch (e) {
    return e instanceof ApiError && e.status === HttpStatus.NOT_FOUND ? null : undefined;
  }
}
export async function alertsFor(id: string, status: Status, signal: AbortSignal) {
  const items: AlertResponse[] = [];
  for (let page = 0; ; page++) {
    const result = await listAlertPage({ deviceId: id, status }, page, alertPageSize, signal);
    items.push(...result.content);
    if (!result.hasNext)
      return items.sort(
        (a, b) =>
          Number(critical(b)) - Number(critical(a)) ||
          Date.parse(b.createdAt) - Date.parse(a.createdAt),
      );
  }
}
async function location(id: string | null, signal: AbortSignal) {
  if (!id) return common.unassigned;
  for (let offset = 0; ; offset += locationPageSize) {
    const entries = await listLocations({ limit: locationPageSize, offset }, signal);
    const found = entries.find((p) => p.id === id);
    if (found) return locationLabel(found);
    if (entries.length < locationPageSize) return r.unavailable;
  }
}
export async function loadCard(id: string, signal: AbortSignal) {
  const device = await getDevice(id, signal);
  const [place, latest, score, open, ack, work, sources, fields, actor] = await Promise.all([
    location(device.locationId, signal).catch(() => r.unavailable),
    optional(getLatestTelemetry(id, signal)),
    optional(getDeviceRisk(id, signal)),
    alertsFor(id, Status.OPEN, signal).catch(() => undefined),
    alertsFor(id, Status.ACKNOWLEDGED, signal).catch(() => undefined),
    listMaintenanceWindows(id).catch(() => undefined),
    listDataSources(id, signal).catch(() => undefined),
    getTelemetryFields(id, undefined, signal).catch(() => undefined),
    me().catch(() => null),
  ]);
  const now = Date.now();
  const level = levelSchema.safeParse(score?.level);
  const risk =
    score === null ? null : score && level.success ? { ...score, level: level.data } : undefined;
  const metrics = Object.entries(latest?.readings ?? {})
    .filter(([, value]) => Number.isFinite(value))
    .map(([key, value]) => ({ key, value }));
  const rank = (key: string) =>
    preferred.includes(key) ? preferred.indexOf(key) : preferred.length;
  metrics.sort((a, b) => rank(a.key) - rank(b.key));
  const age = latest ? now - Date.parse(latest.timestamp) : Infinity;
  const fresh =
    latest === undefined
      ? Fresh.Failed
      : !metrics.length
        ? Fresh.Absent
        : age < -minuteMs || !Number.isFinite(age)
          ? Fresh.Clock
          : age < freshnessMs
            ? Fresh.Recent
            : Fresh.Old;
  const sorted = work?.slice().sort((a, b) => Date.parse(a.startAt) - Date.parse(b.startAt));
  const next =
    sorted?.find((j) => j.status === MaintenanceStatus.ACTIVE) ??
    sorted?.find((j) => j.status === MaintenanceStatus.SCHEDULED);
  const past = sorted?.reverse().find((j) => j.status === MaintenanceStatus.FINISHED);
  const prefs = actor
    ? JSON.stringify(["device-card-review", actor.id, selectedOrganization(), id])
    : null;
  return {
    device,
    place,
    latest,
    metrics,
    fresh,
    risk,
    open,
    ack,
    work,
    next,
    past,
    sources,
    fields,
    prefs,
    now,
    criticalCount: open?.filter(critical).length,
  };
}
export type Snapshot = Awaited<ReturnType<typeof loadCard>>;
const preferences = z.object({
  wide: z.array(z.nativeEnum(Block)).default([]),
  blocks: z.array(z.nativeEnum(Block)).nonempty(),
  keys: z.array(z.string()).max(readingLimit),
});
export function readPreferences(data: Snapshot) {
  const keys = data.metrics.slice(0, readingLimit).map((m) => m.key);
  try {
    const saved = preferences.parse(
      JSON.parse((data.prefs && sessionStorage.getItem(data.prefs)) || "null"),
    );
    const current = saved.keys.filter((key) => data.metrics.some((m) => m.key === key));
    return {
      wide: saved.wide,
      blocks: [...new Set(saved.blocks)],
      keys: current.length ? current : keys,
    };
  } catch {
    return { wide: new Array<Block>(), blocks: defaultBlocks(data), keys };
  }
}
