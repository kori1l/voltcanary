import type { Review } from "../features/native-data/nativeReviewContract";
import type { Dataset } from "../features/native-data/nativeDataApi";
import { sharingDataset, sharingIds, sharingId } from "./nativeSharingFixtures";
export const mutationReview: Review = {
  reviewId: sharingIds.review,
  resourceId: sharingIds.dataset,
  mutationId: sharingId(20),
  createdRecordId: sharingId(21),
  receiptId: sharingIds.receipt,
  revision: 2,
  status: "PREPARED",
  expiresAt: "2099-12-04T00:00:00Z",
  reviewDigest: "a".repeat(64),
  semanticDigest: "b".repeat(64),
  outcomeCode: null,
  typedDiff: {
    operation: "UPDATE",
    key: [{ fieldId: sharingIds.field, literal: { type: "TEXT", value: "order-1" } }],
    values: [
      {
        fieldId: sharingId(30),
        literal: { type: "INT64", value: "9223372036854775806", unit: "1" },
      },
    ],
    mutationId: sharingId(20),
    reviewId: sharingIds.review,
    idempotencyKey: "row-change",
    target: { datasetId: sharingIds.dataset, schemaRevision: 1 },
    expectedRowVersion: "1",
    targetPrecondition: { mode: "NATIVE", generation: sharingIds.generation, dataVersion: 0 },
  },
};
export const mutationDataset: Dataset = {
  ...sharingDataset,
  definition: {
    ...sharingDataset.definition,
    fields: [
      ...sharingDataset.definition.fields,
      { id: sharingId(30), label: "Count", type: "INT64", nullable: true, unit: "1" },
    ],
  },
};
