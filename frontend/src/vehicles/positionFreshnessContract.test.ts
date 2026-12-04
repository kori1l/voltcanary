import { afterEach, expect, it, vi } from "vitest";
import { getPositionEvidence } from "./positionApi";
import { fleetPositions } from "./monitoringApi";

afterEach(() => vi.unstubAllGlobals());

function respond(freshness: unknown) {
  const latest = {
    deviceId: "device",
    sourceId: "gps",
    asOf: "2026-10-01T00:00:00Z",
    freshness,
    position: null,
  };
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL) => {
      const path = String(input);
      const value = path.includes("/vehicles/positions")
        ? [latest]
        : path.includes("/positions/latest")
          ? latest
          : {
              deviceId: "device",
              sourceId: "gps",
              from: "2026-09-30T23:00:00Z",
              to: latest.asOf,
              points: [],
              returnedCount: 0,
              truncated: false,
            };
      return new Response(JSON.stringify(value), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }),
  );
  return latest;
}

it.each(["FRESH", "STALE", "NO_DATA"])(
  "keeps position owner state %s at both API readers",
  async (wire) => {
    const latest = respond(wire);
    const signal = new AbortController().signal;
    expect(
      (await getPositionEvidence("device", "gps", "2026-09-30T23:00:00Z", latest.asOf, signal))
        .latest,
    ).toEqual(latest);
    expect(await fleetPositions([{ deviceId: "device", sourceId: "gps" }], signal)).toEqual([
      latest,
    ]);
  },
);

it.each([0, true, null, "0", "UNKNOWN", "OBSERVED", "fresh"])(
  "rejects malformed or adapter-only state %s in position responses",
  async (value) => {
    const latest = respond(value);
    const signal = new AbortController().signal;
    await expect(
      getPositionEvidence("device", "gps", "2026-09-30T23:00:00Z", latest.asOf, signal),
    ).rejects.toThrow();
    await expect(
      fleetPositions([{ deviceId: "device", sourceId: "gps" }], signal),
    ).rejects.toThrow();
  },
);
