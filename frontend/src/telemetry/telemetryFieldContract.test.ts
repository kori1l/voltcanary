import { afterEach, expect, it, vi } from "vitest";
import { getTelemetryFields } from "./telemetryFieldsApi";

afterEach(() => vi.unstubAllGlobals());

function respond(type: unknown, value: unknown) {
  const field = {
    type,
    value,
    key: "sensor",
    label: "Sensor",
    unit: "1",
    display: true,
    sourceId: "source",
    recordedAt: "2026-10-01T00:00:00Z",
  };
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify([field]), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
  return field;
}

it.each([
  ["number", 0],
  ["boolean", false],
  ["string", "text"],
  ["decimal", "12345678901234567890.123456789012"],
  ["point", { longitude: 180, latitude: -90 }],
  ["spatial_ref", "00000000-0000-0000-0000-000000000001"],
  ["instant", "2026-10-01T00:00:00.123456Z"],
])("reads owner type %s without value coercion", async (type, value) => {
  const field = respond(type, value);
  expect(await getTelemetryFields("device", "source")).toEqual([field]);
});

it.each([
  ["number", "0"],
  ["boolean", "false"],
  ["decimal", 0.1],
  ["point", "0,0"],
  ["point", { longitude: 0 }],
  ["spatial_ref", 42],
  ["instant", false],
  ["NUMBER", 0],
  ["coordinates", { longitude: 0, latitude: 0 }],
  ["domain-facts", "facts"],
  [0, 0],
  [null, 0],
])("rejects mismatched owner type/value %s", async (type, value) => {
  respond(type, value);
  await expect(getTelemetryFields("device")).rejects.toThrow();
});
