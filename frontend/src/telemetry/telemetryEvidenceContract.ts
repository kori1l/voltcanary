export const TelemetryAggregationMode = {
  MIN_MAX_ENVELOPE: "MIN_MAX_ENVELOPE",
  MEASURED_STATES: "MEASURED_STATES",
} as const;
export type TelemetryAggregationMode =
  (typeof TelemetryAggregationMode)[keyof typeof TelemetryAggregationMode];

/** Flags of a usable reading. Any other flag is shown as it was recorded. */
export const ReadingQuality = {
  OK: "OK",
  BACKFILL: "BACKFILL",
} as const;
export type ReadingQuality = (typeof ReadingQuality)[keyof typeof ReadingQuality];
