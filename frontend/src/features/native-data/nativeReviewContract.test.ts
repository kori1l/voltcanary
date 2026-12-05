import type { Row } from "./nativeDataApi";
import { afterEach, expect, it, vi } from "vitest";
import { t } from "../../i18n";
import { nativeDataApi } from "./nativeDataApi";
import { mutationReview, mutationDataset } from "../../test/nativeReviewFixtures";
import { mutationDocument } from "./nativeDocuments";
import { RowMutationOperation } from "./nativeRowMutationContract";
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
it.each([
  "RESERVED",
  "PREPARED",
  "APPLYING",
  "UNKNOWN",
  "SUCCEEDED",
  "FAILED",
  "EXPIRED",
  "CANCELLED",
])("admits the current native review lifecycle: %s", async (status) => {
  reply({ ...mutationReview, status });
  const result = await nativeDataApi.inspect(mutationReview.reviewId);
  expect(result.status).toBe(status);
  expect(result.typedDiff?.values?.[0].literal.value).toBe("9223372036854775806");
});
it.each(["RUNNING", "REJECTED", "ACTIVE", 0, true])(
  "rejects foreign review states at the actual API: %s",
  async (status) => {
    reply({ ...mutationReview, status });
    await expect(nativeDataApi.inspect(mutationReview.reviewId)).rejects.toThrow(
      t("nativeReview.invalidResponse"),
    );
  },
);
it.each(["UPSERT", "READ", "update", 0, true])(
  "rejects foreign row operations: %s",
  async (operation) => {
    reply({ ...mutationReview, typedDiff: { ...mutationReview.typedDiff, operation } });
    await expect(nativeDataApi.inspect(mutationReview.reviewId)).rejects.toThrow(
      t("nativeReview.invalidResponse"),
    );
  },
);
it("rejects malformed review identities, digests and value-pair arrays", async () => {
  for (const change of [
    { reviewId: "invalid" },
    { reviewDigest: "not-a-digest" },
    { revision: 0 },
    { typedDiff: { operation: "UPDATE", key: "not-an-array" } },
  ]) {
    reply({ ...mutationReview, ...change });
    await expect(nativeDataApi.inspect(mutationReview.reviewId)).rejects.toThrow(
      t("nativeReview.invalidResponse"),
    );
  }
});
it("keeps nullable reservations distinct from prepared row diffs", async () => {
  const reserved = {
    ...mutationReview,
    status: "RESERVED",
    revision: 1,
    typedDiff: null,
    reviewDigest: null,
    semanticDigest: null,
  };
  reply(reserved);
  expect(await nativeDataApi.inspect(mutationReview.reviewId)).toEqual(reserved);
});
it("the mutation builder rejects unknown operations without changing supported wire names", () => {
  const row: Row = {
    recordId: "record",
    recordVersion: "1",
    values: { [mutationDataset.definition.keyFieldIds[0]]: { type: "TEXT", value: "order-1" } },
  };
  const document = mutationDocument(
    mutationDataset,
    mutationReview,
    "request",
    RowMutationOperation.DELETE,
    {},
    row,
  );
  expect(document.spec.operation).toBe("DELETE");
  expect(document.spec.values).toEqual([]);
  expect(() =>
    Reflect.apply(mutationDocument, undefined, [
      mutationDataset,
      mutationReview,
      "request",
      "UPSERT",
      {},
      row,
    ]),
  ).toThrow(t("nativeReview.invalidMutationRequest"));
});
