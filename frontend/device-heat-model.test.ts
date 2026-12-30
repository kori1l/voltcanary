import { expect, it } from "vitest";
import { cellId, heatSources, Measure, valueOf } from "./device-heat-model";
import type { Sample } from "./device-detail-data";

const firstMonday = "2026-09-28T08:05:00",
  nextMonday = "2026-10-05T08:05:00",
  end = Date.parse("2026-10-05T09:00:00");
const mondayIndex = 0,
  morningHour = 8;
const source = "test-meter";
const sample = (timestamp: string, value: number, sourceId = source): Sample => ({
  at: Date.parse(timestamp),
  timestamp,
  value,
  sourceId,
});
it("weights calendar dates equally and keeps zero readings distinct from missing hours", () => {
  const [result] = heatSources(
    [sample(firstMonday, 0), sample(nextMonday, 10), sample("2026-10-05T08:35:00", 30)],
    end,
  );
  const cell = result.cells.get(cellId(mondayIndex, morningHour))!;
  expect(valueOf(cell, Measure.Mean)).toBe(10);
  expect(valueOf(cell, Measure.Count)).toBe(3);
  expect(valueOf(cell, Measure.Peak)).toBe(30);
  expect(valueOf(cell, Measure.Coverage)).toBe(2);
  expect(result.repeated).toBe(1);
  expect(result.cells.size).toBe(1);
  expect(cell.dates.map((d) => d.mean)).toEqual([20, 0]);
});
it("separates sources, ignores unidentified readings and excludes the end boundary", () => {
  const sources = heatSources(
    [
      sample(firstMonday, 0),
      sample(firstMonday, 5, "other"),
      sample(nextMonday, 99, ""),
      sample("2026-10-05T09:00:00", 10),
    ],
    end,
  );
  expect(sources.map((s) => [s.source, s.observed, s.repeated])).toEqual([
    [source, 1, 0],
    ["other", 1, 0],
  ]);
});
