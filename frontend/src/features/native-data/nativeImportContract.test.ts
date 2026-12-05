import { afterEach, expect, it, vi } from "vitest";
import { nativeDataApi } from "./nativeDataApi";
import {
  nativeImportColumnsSchema,
  nativeImportProgressSchema,
  nativeImportReviewSchema,
} from "./nativeImportContract";

afterEach(() => vi.unstubAllGlobals());

it.each(["NULL", "OTHER", "TEAM"])(
  "rejects non-field source kinds in saved import columns: %s",
  (sourceType) => {
    expect(
      nativeImportColumnsSchema.safeParse([
        {
          sourceColumn: "Value",
          sourceType,
          sourceUnit: null,
          targetFieldId: "field",
          emptyValue: "REJECT",
          conversions: [],
        },
      ]).success,
    ).toBe(false);
  },
);

const capabilities = {
  modes: ["ATOMIC_INSERT"],
  formats: ["CSV"],
  maxSourceBytes: 1_048_576,
  maxAtomicRows: 500,
  maxReplacementRows: 500,
  maxChunkedRows: 10_000,
};

it.each(["RUNNING", "UNKNOWN", 0, true])(
  "rejects an invalid mode from the actual capability API: %s",
  async (mode) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(
        async () =>
          new Response(JSON.stringify({ ...capabilities, modes: [mode] }), {
            status: 200,
            headers: { "Content-Type": "application/json" },
          }),
      ),
    );
    await expect(nativeDataApi.importCapabilities()).rejects.toThrow();
  },
);

it("preserves a restricted owner capability subset and its row budgets", async () => {
  const value = { ...capabilities, modes: ["STAGED_REPLACE"], formats: ["JSONL"] };
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify(value), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
  await expect(nativeDataApi.importCapabilities()).resolves.toEqual(value);
});

it("checks mapping discriminators while preserving exact conversion configuration", () => {
  const column = {
    sourceColumn: "amount",
    sourceType: "TEXT",
    sourceUnit: "V",
    targetFieldId: "field",
    emptyValue: "REJECT",
    conversions: [{ method: "parse_decimal", decimalSeparator: ",", scale: 3, rounding: "REJECT" }],
  };
  expect(nativeImportColumnsSchema.parse([column])).toEqual([column]);
  expect(nativeImportColumnsSchema.safeParse([{ ...column, emptyValue: "unknown" }]).success).toBe(
    false,
  );
  expect(
    nativeImportColumnsSchema.safeParse([{ ...column, conversions: [{ method: "add" }] }]).success,
  ).toBe(false);
});

it("rejects review-only states in durable progress and preserves explicit null outcome", () => {
  const progress = {
    jobId: "import",
    status: "RUNNING",
    revision: 1,
    committedRows: 0,
    chunkSize: 100,
    generation: "generation",
    dataVersion: 4,
    outcomeCode: null,
  };
  expect(nativeImportProgressSchema.parse(progress)).toEqual(progress);
  expect(nativeImportProgressSchema.safeParse({ ...progress, status: "PREPARED" }).success).toBe(
    false,
  );
  expect(nativeImportProgressSchema.safeParse({ ...progress, status: "EXPIRED" }).success).toBe(
    false,
  );
});

it("admits a partial review only with the matching durable status and outcome", () => {
  const review = {
    id: "import",
    status: "PARTIAL",
    reviewDigest: "digest",
    expiresAt: "2026-12-04T01:00:00Z",
    totalRows: 101,
    processedRows: 101,
    unprocessedRows: 0,
    validRows: 101,
    invalidRows: 0,
    validationComplete: true,
    displayedErrorsTruncated: false,
    errors: [],
    typedDiff: { idempotencyKey: "key", inserts: 101, updates: 0, deletes: 0 },
    progress: {
      jobId: "import",
      status: "PARTIAL",
      revision: 2,
      committedRows: 100,
      chunkSize: 100,
      generation: "generation",
      dataVersion: 4,
      outcomeCode: "TARGET_STALE",
    },
    outcomeCode: "TARGET_STALE",
  };
  expect(nativeImportReviewSchema.safeParse(review).success).toBe(true);
  expect(
    nativeImportReviewSchema.safeParse({
      ...review,
      progress: { ...review.progress, status: "RUNNING" },
    }).success,
  ).toBe(false);
  expect(nativeImportReviewSchema.safeParse({ ...review, outcomeCode: null }).success).toBe(false);
});
