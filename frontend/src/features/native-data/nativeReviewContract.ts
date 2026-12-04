import { z } from "zod";
import { t } from "../../i18n";
import { canonicalGuidSchema, sha256DigestSchema } from "../../shared/protocolSchemas";
import { rowMutationOperationSchema } from "./nativeRowMutationContract";
/** Shared collection/row review lifecycle; each workflow owns its transition rules. */
export const nativeReviewStatusSchema = z.enum([
  "RESERVED",
  "PREPARED",
  "APPLYING",
  "UNKNOWN",
  "SUCCEEDED",
  "FAILED",
  "EXPIRED",
  "CANCELLED",
]);
export const NativeReviewStatus = nativeReviewStatusSchema.enum;
export type NativeReviewStatus = z.infer<typeof nativeReviewStatusSchema>;
const reviewValuePairSchema = z
  .object({
    fieldId: canonicalGuidSchema,
    literal: z
      .object({ type: z.string(), value: z.json(), unit: z.string().optional() })
      .passthrough(),
  })
  .passthrough();
export const nativeReviewSchema = z
  .object({
    reviewId: canonicalGuidSchema,
    resourceId: canonicalGuidSchema,
    mutationId: canonicalGuidSchema.optional(),
    createdRecordId: canonicalGuidSchema.optional(),
    fieldIdsByKey: z.record(z.string(), canonicalGuidSchema).optional(),
    revision: z.number().int().positive(),
    reviewDigest: sha256DigestSchema.nullable(),
    semanticDigest: sha256DigestSchema.nullable(),
    status: nativeReviewStatusSchema,
    expiresAt: z.string().datetime({ offset: true }),
    receiptId: canonicalGuidSchema,
    outcomeCode: z.string().nullable(),
    typedDiff: z
      .object({
        operation: rowMutationOperationSchema.optional(),
        key: z.array(reviewValuePairSchema).optional(),
        values: z.array(reviewValuePairSchema).optional(),
      })
      .passthrough()
      .nullable(),
    result: z.unknown().optional(),
  })
  .passthrough();
export type Review = z.infer<typeof nativeReviewSchema>;
export const nativeReviewStatusLabels = {
  RESERVED: "nativeReview.reserved",
  PREPARED: "nativeReview.prepared",
  APPLYING: "nativeReview.applying",
  UNKNOWN: "nativeReview.unknown",
  SUCCEEDED: "nativeReview.succeeded",
  FAILED: "nativeReview.failed",
  EXPIRED: "nativeReview.expired",
  CANCELLED: "nativeReview.cancelled",
} as const satisfies Record<NativeReviewStatus, string>;
export function parseNativeReview(value: unknown): Review {
  const result = nativeReviewSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeReview.invalidResponse"));
  return result.data;
}
