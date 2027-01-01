import type { DashboardDefinition, DashboardWidget } from "../dashboards/dashboardsApi";
import type { DashboardQueryBatch, WidgetQueryPanel } from "../dashboards/dashboardQueriesApi";
import { DashboardScopeMode } from "../dashboards/dashboardScopeContract";
import { PositionFreshness, type PositionPoint } from "../vehicles/positionApi";

/**
 * One reviewed dashboard with numeric, boolean, text, empty and stale evidence. The component tests and
 * the browser review page render the same data, so measurements and assertions describe one preview.
 */
export const PREVIEW_WIDGET = {
  speed: "speed",
  doors: "doors",
  stop: "stop",
  empty: "empty",
  temperature: "temperature",
  map: "map",
  doorHistory: "door-history",
  stopHistory: "stop-history",
  chart: "chart",
} as const;
export type PreviewWidgetId = (typeof PREVIEW_WIDGET)[keyof typeof PREVIEW_WIDGET];

const DEVICE = "03713728-bb99-4f7c-abf6-0a102863fc16";
const SOURCE = "synthetic-bus";
const FROM = "2026-12-31T09:00:00Z";
const TO = "2026-12-31T10:00:00Z";
const READY = "ready";
const CARD_ROWS = 1;
const CHART_ROWS = 5;
const MAP_ROWS = 6;
const SAMPLE_SECONDS = 20;
const SAMPLES = 60;
/** Observations in this range are missing, so charts must break their line here. */
const MISSING = { from: 25, to: 35 };
const DOOR_PERIOD = 12;
const DOOR_OPEN_SAMPLES = 4;
const LONG_STOP_NAME = "Central Railway Station, western entrance, platform 14";
const MS_PER_SECOND = 1000;

const FIELD = {
  speed: "speedKmh",
  doors: "transport.doorsOpen",
  stop: "transport.nextStopId",
  absent: "transport.destination",
} as const;

function point(index: number): PositionPoint {
  const at = new Date(Date.parse(FROM) + index * SAMPLE_SECONDS * MS_PER_SECOND).toISOString();
  const observed = { label: "", unit: "", display: true };
  return {
    recordedAt: at,
    receivedAt: at,
    latitude: 60.17 + index / 10_000,
    longitude: 24.94 + index / 10_000,
    speedKmh: Math.round(30 + 12 * Math.sin(index / 6)),
    headingDeg: 40,
    quality: ["OK"],
    fields: {
      [FIELD.doors]: {
        ...observed,
        type: "boolean",
        value: index % DOOR_PERIOD < DOOR_OPEN_SAMPLES,
      },
      [FIELD.stop]: { ...observed, type: "string", value: LONG_STOP_NAME },
    },
  };
}
const points = Array.from({ length: SAMPLES }, (_, index) => index)
  .filter((index) => index < MISSING.from || index >= MISSING.to)
  .map(point);
const latest = points[points.length - 1];

const evidence = (freshness: PositionFreshness) => ({
  devices: [{ id: DEVICE, name: "Bus 4" }],
  positions: {
    latest: { deviceId: DEVICE, sourceId: SOURCE, asOf: TO, freshness, position: latest },
    history: {
      deviceId: DEVICE,
      sourceId: SOURCE,
      from: FROM,
      to: TO,
      points,
      returnedCount: points.length,
      truncated: false,
    },
  },
});
const fresh = evidence(PositionFreshness.FRESH);
const data: Record<PreviewWidgetId, Record<string, unknown>> = {
  speed: fresh,
  doors: evidence(PositionFreshness.STALE),
  stop: fresh,
  empty: fresh,
  temperature: {
    devices: fresh.devices,
    value: {
      deviceId: DEVICE,
      metric: "temperatureC",
      unit: "C",
      value: -21.5,
      measuredAt: TO,
      quality: "OK",
    },
  },
  map: evidence(PositionFreshness.STALE),
  "door-history": fresh,
  "stop-history": fresh,
  chart: {
    devices: fresh.devices,
    series: [
      {
        deviceId: DEVICE,
        metric: "temperatureC",
        unit: "C",
        buckets: points.map((item, index) => ({
          minimum: 20 + (index % 5),
          maximum: 22 + (index % 5),
          first_value: 20 + (index % 5),
          last_value: 22 + (index % 5),
          sampleCount: 2,
          gapCount: index === MISSING.from ? 1 : 0,
          firstAt: item.recordedAt,
          lastAt: item.recordedAt,
          minimumAt: item.recordedAt,
          maximumAt: item.recordedAt,
          unit: "C",
        })),
      },
    ],
  },
};

function widget(
  id: PreviewWidgetId,
  type: string,
  title: string,
  presentation: Record<string, unknown>,
): DashboardWidget {
  return {
    id,
    type,
    typeVersion: 1,
    title,
    binding: { mode: DashboardScopeMode.FIXED, deviceIds: [DEVICE] },
    query: { sourceId: SOURCE, time: { mode: "RELATIVE", preset: "LAST_1_HOUR", timezone: "UTC" } },
    presentation: { showTitle: true, ...presentation },
    navigation: {},
    payload: {},
  } as DashboardWidget;
}

const widgets = [
  widget("speed", "vehicle-value", "Speed", { vehicleField: FIELD.speed }),
  widget("doors", "vehicle-value", "Doors", { vehicleField: FIELD.doors }),
  widget("stop", "vehicle-value", "Next stop", { vehicleField: FIELD.stop }),
  widget("empty", "vehicle-value", "Destination", { vehicleField: FIELD.absent, showTitle: false }),
  widget("temperature", "latest-value", "Temperature", {}),
  widget("map", "vehicle-map", "Route", { showTitle: false, showMapDetails: false }),
  widget("door-history", "vehicle-timeline", "Door history", {
    vehicleField: FIELD.doors,
    visualization: "line",
  }),
  widget("stop-history", "vehicle-timeline", "Stop history", { vehicleField: FIELD.stop }),
  widget("chart", "time-series", "Temperature history", { visualization: "line" }),
];
const cards = new Set<string>(["speed", "doors", "stop", "empty", "temperature"]);
const height = (id: string) =>
  cards.has(id) ? CARD_ROWS : id === PREVIEW_WIDGET.map ? MAP_ROWS : CHART_ROWS;

/** Same left-to-right packing as the owner's composition: thirds for cards, full width for the rest. */
function pack(columns: number, cardColumns: number) {
  let x = 0,
    y = 0,
    row = 0;
  return widgets.map(({ id }) => {
    const w = cards.has(id) ? cardColumns : columns,
      h = height(id);
    if (x + w > columns) {
      y += row;
      x = 0;
      row = 0;
    }
    const placement = { widgetId: id, x, y, w, h };
    x += w;
    row = Math.max(row, h);
    return placement;
  });
}

export const previewDefinition: DashboardDefinition = {
  schemaVersion: 1,
  name: "Reviewed bus dashboard",
  description: "",
  defaultContext: {
    scope: { mode: DashboardScopeMode.FIXED, deviceIds: [DEVICE] },
    time: { mode: "RELATIVE", preset: "LAST_1_HOUR", timezone: "UTC" },
  },
  sections: [],
  widgets,
  layouts: { desktop: pack(12, 4), tablet: pack(6, 2), mobile: pack(1, 1) },
};

const panel = (id: PreviewWidgetId): WidgetQueryPanel => ({
  widgetId: id,
  status: READY,
  data: data[id],
  contextHash: "synthetic",
  time: {
    from: FROM,
    to: TO,
    asOf: TO,
    timezone: "UTC",
    override: false,
    compareFrom: null,
    compareTo: null,
    comparisonBasis: "NONE",
  },
  requestedCount: 1,
  evaluatedCount: 1,
  receivedAt: TO,
  measuredAt: TO,
  provenance: {},
  errorCode: null,
  explanation: null,
});
const batch: DashboardQueryBatch = {
  dashboardId: "preview",
  revision: 0,
  draftEtag: null,
  contextHash: "synthetic",
  asOf: TO,
  returnedAt: TO,
  cached: false,
  panels: Object.values(PREVIEW_WIDGET).map(panel),
};

/** Answers the two reads of the shared preview. Any other request is refused, so nothing leaves the page. */
export async function answerPreview(input: RequestInfo | URL): Promise<Response> {
  const url = input instanceof Request ? input.url : String(input);
  if (url.endsWith("/dashboards/preview/query")) return Response.json(batch);
  if (url.endsWith("widget-types")) return Response.json([]);
  return new Response(null, { status: 404 });
}
