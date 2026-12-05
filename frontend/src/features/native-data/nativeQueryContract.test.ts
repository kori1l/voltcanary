import { describe, expect, it } from "vitest";
import { nativeQueryPageSchema, nativeTemporalResultSchema } from "./nativeQueryContract";

const manifest = { dataVersion: 4, consistency: "SNAPSHOT", snapshotId: "snapshot" };

describe("native query wire admission", () => {
  it("keeps exact record versions and decimal strings in known snapshot results", () => {
    const row = {
      recordId: "00000000-0000-0000-0000-000000000001",
      recordVersion: "9223372036854775806",
      values: {
        "00000000-0000-0000-0000-000000000002": {
          type: "DECIMAL",
          value: "999999999999999.999",
          unit: "V",
        },
      },
    };
    expect(
      nativeTemporalResultSchema.parse({
        status: "KNOWN",
        reason: null,
        row,
        readManifest: manifest,
      }).row,
    ).toEqual(row);
  });

  it.each([0, true, "COVERED", "known", null])(
    "rejects foreign or coerced as-of status %s",
    (status) => {
      expect(
        nativeTemporalResultSchema.safeParse({
          status,
          reason: null,
          row: {},
          readManifest: manifest,
        }).success,
      ).toBe(false);
    },
  );

  it.each(["SOURCE_CAPTURE_UNAVAILABLE", "ASOF_MISSING ", 0, null])(
    "rejects an unsupported unknown reason %s",
    (reason) => {
      expect(
        nativeTemporalResultSchema.safeParse({
          status: "UNKNOWN",
          reason,
          row: null,
          readManifest: manifest,
        }).success,
      ).toBe(false);
    },
  );

  it("does not admit a known row as an unknown result", () => {
    expect(
      nativeTemporalResultSchema.safeParse({
        status: "UNKNOWN",
        reason: "ASOF_MISSING",
        row: { recordId: "00000000-0000-0000-0000-000000000001", recordVersion: "1", values: {} },
        readManifest: manifest,
      }).success,
    ).toBe(false);
  });

  it("distinguishes drift in live pages from history and snapshot completion", () => {
    const page = {
      rows: [],
      nextCursor: null,
      completeness: "UNKNOWN",
      truncationReason: "LIVE_DATA_CHANGED",
      readManifest: { dataVersion: 4, consistency: "LIVE" },
    };
    expect(nativeQueryPageSchema.safeParse(page).success).toBe(true);
    expect(
      nativeQueryPageSchema.safeParse({
        ...page,
        readManifest: { dataVersion: 4, consistency: "HISTORY" },
      }).success,
    ).toBe(false);
    expect(nativeQueryPageSchema.safeParse({ ...page, completeness: "COMPLETE" }).success).toBe(
      false,
    );
    expect(
      nativeQueryPageSchema.safeParse({
        ...page,
        completeness: "PARTIAL",
        truncationReason: "PAGE_LIMIT",
      }).success,
    ).toBe(false);
  });
});
