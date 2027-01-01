import { TelemetrySample } from "./telemetry.types";

const MIN_GAP_INTERVAL_MS = 60_000;
const SAMPLING_GAP_MULTIPLIER = 3;

export type MeasuredSample<Sample extends TelemetrySample = TelemetrySample> = Sample & {
  value: number;
};
export const isMeasuredSample = <Sample extends TelemetrySample>(
  sample: Sample,
): sample is MeasuredSample<Sample> => sample.value !== null && Number.isFinite(sample.value);

/** A gap is explicit missing data or more than three typical sampling intervals. */
export function splitSampleSegments(series: TelemetrySample[]) {
  const intervals = series
    .slice(1)
    .map((sample, index) => Date.parse(sample.timestamp) - Date.parse(series[index].timestamp))
    .filter((value) => value > 0)
    .sort((a, b) => a - b);
  const typical = intervals.length
    ? intervals[Math.floor((intervals.length - 1) / 2)]
    : MIN_GAP_INTERVAL_MS;
  const limit = Math.max(typical * SAMPLING_GAP_MULTIPLIER, MIN_GAP_INTERVAL_MS);
  const segments: MeasuredSample[][] = [];
  let segment: MeasuredSample[] = [];
  for (const sample of series) {
    if (!isMeasuredSample(sample) || !Number.isFinite(Date.parse(sample.timestamp))) {
      if (segment.length) segments.push(segment);
      segment = [];
      continue;
    }
    if (
      segment.length &&
      Date.parse(sample.timestamp) - Date.parse(segment[segment.length - 1].timestamp) > limit
    ) {
      segments.push(segment);
      segment = [];
    }
    segment.push(sample);
  }
  if (segment.length) segments.push(segment);
  return segments;
}
