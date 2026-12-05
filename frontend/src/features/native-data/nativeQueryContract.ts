import { nativeLiteralSchema, nativeRecordVersionSchema } from "./nativeLiteralContract";
import { canonicalGuidSchema } from "../../shared/protocolSchemas";
import { z } from "zod";

export const NATIVE_QUERY_PAGE_ROWS = 25;
export const MAX_ASOF_KEY_FIELDS = 8;
export const MAX_ASOF_SPLIT_SEGMENTS = 513;

export const QueryReadMode = { LIVE: "LIVE", SNAPSHOT: "SNAPSHOT" } as const;
export const QueryConsistency = { ...QueryReadMode, HISTORY: "HISTORY" } as const;
export const QueryCompleteness = {
  PARTIAL: "PARTIAL",
  UNKNOWN: "UNKNOWN",
  COMPLETE: "COMPLETE",
} as const;
export const QueryPageReason = {
  PAGE_LIMIT: "PAGE_LIMIT",
  LIVE_DATA_CHANGED: "LIVE_DATA_CHANGED",
} as const;
export const AsOfStatus = { KNOWN: "KNOWN", UNKNOWN: "UNKNOWN" } as const;
export const AsOfReason = {
  ASOF_MISSING: "ASOF_MISSING",
  ASOF_AMBIGUOUS: "ASOF_AMBIGUOUS",
  ASOF_INTERVAL_UNKNOWN: "ASOF_INTERVAL_UNKNOWN",
} as const;
export type AsOfReason = (typeof AsOfReason)[keyof typeof AsOfReason];

/** UI request selection is independent of the graph's EVENT_TIME/INTERVAL_SPLIT vocabulary. */
export const TemporalQueryMode = { POINT: "POINT", SPLIT: "SPLIT" } as const;
export type TemporalQueryMode = (typeof TemporalQueryMode)[keyof typeof TemporalQueryMode];
export const temporalQueryModeSchema = z.enum(TemporalQueryMode);

const rowSchema = z
  .object({
    recordId: canonicalGuidSchema,
    recordVersion: nativeRecordVersionSchema,
    values: z.record(canonicalGuidSchema, nativeLiteralSchema),
  })
  .passthrough();
const readManifestSchema = z
  .object({
    dataVersion: z.number().int().nonnegative(),
    consistency: z.enum(QueryConsistency),
    snapshotId: z.string().nullable().optional(),
  })
  .passthrough()
  .refine(
    (value) => (value.consistency === QueryConsistency.SNAPSHOT) === (value.snapshotId != null),
    "Snapshot identity does not match read consistency",
  );

export const nativeQueryPageSchema = z
  .object({
    rows: z.array(rowSchema),
    nextCursor: z.string().nullable(),
    completeness: z.enum(QueryCompleteness),
    truncationReason: z.enum(QueryPageReason).nullable(),
    readManifest: readManifestSchema,
  })
  .passthrough()
  .refine((value) => {
    switch (value.completeness) {
      case QueryCompleteness.PARTIAL:
        return value.nextCursor !== null && value.truncationReason === QueryPageReason.PAGE_LIMIT;
      case QueryCompleteness.UNKNOWN:
        return (
          value.nextCursor === null &&
          value.truncationReason === QueryPageReason.LIVE_DATA_CHANGED &&
          value.readManifest.consistency === QueryConsistency.LIVE
        );
      case QueryCompleteness.COMPLETE:
        return value.nextCursor === null && value.truncationReason === null;
    }
  }, "Query page metadata is inconsistent");

export const temporalMatchSchema = z.discriminatedUnion("status", [
  z.object({ status: z.literal(AsOfStatus.KNOWN), reason: z.null(), row: rowSchema }).passthrough(),
  z
    .object({ status: z.literal(AsOfStatus.UNKNOWN), reason: z.enum(AsOfReason), row: z.null() })
    .passthrough(),
]);
export type TemporalMatch = z.infer<typeof temporalMatchSchema>;
export type TemporalSegment = TemporalMatch & { start: string; end: string };
export type Page = z.infer<typeof nativeQueryPageSchema>;
const snapshotManifestSchema = readManifestSchema.refine(
  (value) => value.consistency === QueryConsistency.SNAPSHOT,
  "As-of reads require snapshot consistency",
);
export const nativeTemporalResultSchema = temporalMatchSchema.and(
  z.object({ readManifest: snapshotManifestSchema }),
);
export const nativeTemporalSplitSchema = z
  .object({
    readManifest: snapshotManifestSchema,
    segments: z
      .array(temporalMatchSchema.and(z.object({ start: z.string(), end: z.string() })))
      .nonempty()
      .max(MAX_ASOF_SPLIT_SEGMENTS),
  })
  .passthrough();
