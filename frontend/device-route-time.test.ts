import { expect, it } from "vitest";
import { positionAt } from "./device-route-time";
const start = "2026-12-11T05:18:09Z";
const point = {
  recordedAt: start,
  receivedAt: start,
  latitude: 60,
  longitude: 24,
  speedKmh: 0,
  headingDeg: null,
  quality: [],
};
const at = Date.parse(start);
it("never shows a future GPS fix or a point beyond the tolerance", () => {
  expect(positionAt([], at)).toBeUndefined();
  expect(positionAt([point], at - 1)).toBeUndefined();
  expect(positionAt([point], at + 10000)).toBe(point);
  expect(positionAt([point], at + 10001)).toBeUndefined();
});
it("keeps the last observed fix until the next one is recorded", () => {
  const next = { ...point, recordedAt: "2026-12-11T05:18:14Z" };
  expect(positionAt([point, next], at + 4999)).toBe(point);
  expect(positionAt([point, next], at + 5000)).toBe(next);
});
