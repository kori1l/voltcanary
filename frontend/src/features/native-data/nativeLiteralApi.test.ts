import { afterEach, expect, it, vi } from "vitest";
import { nativeDataApi, type Dataset } from "./nativeDataApi";
import { mutationReview } from "../../test/nativeReviewFixtures";
import {
  sharingDataset,
  sharedDescription,
  sharedTable,
  sharingIds,
  sharingId,
} from "../../test/nativeSharingFixtures";

afterEach(() => vi.unstubAllGlobals());
function reply(body: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify(body), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
}
const row = (literal: unknown) => ({
  recordId: sharingId(40),
  recordVersion: "9223372036854775807",
  values: { [sharingIds.field]: literal },
});
const page = (literal: unknown) => ({
  rows: [row(literal)],
  nextCursor: null,
  completeness: "COMPLETE",
  truncationReason: null,
  readManifest: { dataVersion: 1, consistency: "LIVE" },
});
it.each([
  { type: "BOOLEAN", value: "false" },
  { type: "INT64", value: "9223372036854775808" },
  { type: "OTHER", value: null },
])(
  "rejects malformed literals through actual own/shared/history/temporal/review paths: %o",
  async (literal) => {
    reply(page(literal));
    await expect(nativeDataApi.query(sharingDataset, null)).rejects.toThrow();
    await expect(
      nativeDataApi.queryShared(sharingIds.workspace, sharedTable, sharedDescription, null),
    ).rejects.toThrow();
    await expect(
      nativeDataApi.historyPage(
        sharingDataset.id,
        sharingIds.generation,
        1,
        {
          recordIdFieldId: sharingId(41),
          definition: { revision: 1, fields: sharingDataset.definition.fields },
          firstDataVersion: 1,
          lastDataVersion: 1,
          maxQueryCuts: 8,
        },
        null,
      ),
    ).rejects.toThrow();
    reply({
      status: "KNOWN",
      reason: null,
      row: row(literal),
      readManifest: { dataVersion: 1, consistency: "SNAPSHOT", snapshotId: sharingId(42) },
    });
    await expect(
      nativeDataApi.lookupTemporal(
        sharingDataset,
        sharingId(42),
        sharingId(43),
        [],
        "2026-12-05T01:02:03Z",
      ),
    ).rejects.toThrow();
    reply({
      ...mutationReview,
      typedDiff: { ...mutationReview.typedDiff, values: [{ fieldId: sharingIds.field, literal }] },
    });
    await expect(nativeDataApi.inspect(mutationReview.reviewId)).rejects.toThrow();
  },
);
it("keeps exact strings in accepted row payloads and rejects invalid row identity/version", async () => {
  const numericDataset: Dataset = {
    ...sharingDataset,
    definition: {
      ...sharingDataset.definition,
      fields: [{ id: sharingIds.field, label: "Count", type: "INT64", nullable: false, unit: "1" }],
    },
  };
  const literal = { type: "INT64", value: "9223372036854775807", unit: "1" };
  reply(page(literal));
  expect((await nativeDataApi.query(numericDataset, null)).rows[0]).toEqual(row(literal));
  for (const patch of [
    { recordId: "bad" },
    { recordVersion: "0" },
    { recordVersion: "9223372036854775808" },
  ]) {
    reply({ ...page(literal), rows: [{ ...row(literal), ...patch }] });
    await expect(nativeDataApi.query(numericDataset, null)).rejects.toThrow();
  }
});
