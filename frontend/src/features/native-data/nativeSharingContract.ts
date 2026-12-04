import { canonicalGuidSchema, sha256DigestSchema } from "../../shared/protocolSchemas";
import { z } from "zod";
import { t } from "../../i18n";
import { ResourceSubjectKind, resourceSubjectKindSchema } from "../../shared/resourceAuthorization";
export { ResourceSubjectKind, resourceSubjectKindSchema };

export const nativeAccessActionSchema = z.enum(["READ", "HISTORY", "INSERT", "UPDATE", "DELETE"]);
export const NativeAccessAction = nativeAccessActionSchema.enum;
export type NativeAccessAction = z.infer<typeof nativeAccessActionSchema>;
export const nativeRowScopeModeSchema = z.enum(["ALL", "IDS"]);
export const NativeRowScopeMode = nativeRowScopeModeSchema.enum;
export const nativeAccessReviewStatusSchema = z.enum(["PREPARED", "SUCCEEDED", "CANCELLED"]);
export const NativeAccessReviewStatus = nativeAccessReviewStatusSchema.enum;
export const nativeAccessGrantStatusSchema = z.enum(["ACTIVE", "REVOKED"]);
export const NativeAccessGrantStatus = nativeAccessGrantStatusSchema.enum;
export const sharingPolicy = {
  maxFields: 64,
  maxRecords: 500,
  maxGrants: 1000,
  maxDiscoveryRows: 100,
  maxKeyCharacters: 160,
  reviewRevision: 1,
  initialGrantRevision: 1,
  revokedGrantRevision: 2,
  jsonIndentation: 2,
} as const;
const identifier = canonicalGuidSchema;
const digest = sha256DigestSchema;
const uniqueIds = (max: number) =>
  z
    .array(identifier)
    .max(max)
    .refine((values) => new Set(values).size === values.length);
const idempotencyKey = z
  .string()
  .min(1)
  .max(sharingPolicy.maxKeyCharacters)
  .refine((value) => value.trim().length > 0 && !value.includes("\0"));
export const nativeSharingPolicySchema = z
  .object({
    readFieldIds: uniqueIds(sharingPolicy.maxFields).min(1),
    writeFieldIds: uniqueIds(sharingPolicy.maxFields),
    rows: z
      .object({ mode: nativeRowScopeModeSchema, recordIds: uniqueIds(sharingPolicy.maxRecords) })
      .strict(),
    actions: z
      .array(nativeAccessActionSchema)
      .min(1)
      .max(nativeAccessActionSchema.options.length)
      .refine((values) => new Set(values).size === values.length),
  })
  .strict()
  .refine(
    (policy) =>
      policy.actions.includes(NativeAccessAction.READ) &&
      policy.writeFieldIds.every((id) => policy.readFieldIds.includes(id)) &&
      (policy.rows.mode !== NativeRowScopeMode.ALL || policy.rows.recordIds.length === 0) &&
      (!policy.actions.includes(NativeAccessAction.INSERT) ||
        policy.rows.mode === NativeRowScopeMode.ALL) &&
      (!(
        policy.actions.includes(NativeAccessAction.INSERT) ||
        policy.actions.includes(NativeAccessAction.UPDATE)
      ) ||
        policy.writeFieldIds.length > 0),
    "Inconsistent access policy",
  );
export type SharingPolicy = z.infer<typeof nativeSharingPolicySchema>;
export const nativeSharingDefinitionSchema = z
  .object({
    workspaceId: identifier,
    subject: z.object({ kind: resourceSubjectKindSchema, id: identifier }).strict(),
    policy: nativeSharingPolicySchema,
  })
  .strict();
export type SharingDefinition = z.infer<typeof nativeSharingDefinitionSchema>;
const nativeSharingPreparationSchema = z
  .object({ definition: nativeSharingDefinitionSchema, idempotencyKey })
  .strict();
const receiptSchema = z
  .object({
    receiptId: identifier,
    reviewId: identifier,
    grantId: identifier,
    datasetId: identifier,
    workspaceId: identifier,
    revision: z.literal(sharingPolicy.initialGrantRevision),
    reviewDigest: digest,
  })
  .passthrough();
export const nativeSharingReviewSchema = z
  .object({
    reviewId: identifier,
    grantId: identifier,
    status: nativeAccessReviewStatusSchema,
    reviewRevision: z.literal(sharingPolicy.reviewRevision),
    reviewDigest: digest,
    idempotencyKey,
    expiresAt: z.string().datetime({ offset: true }),
    definition: nativeSharingDefinitionSchema,
    receipt: receiptSchema.optional(),
  })
  .passthrough()
  .refine(
    (review) =>
      (review.status === NativeAccessReviewStatus.SUCCEEDED) === (review.receipt !== undefined) &&
      (!review.receipt ||
        (review.receipt.reviewId === review.reviewId &&
          review.receipt.grantId === review.grantId &&
          review.receipt.workspaceId === review.definition.workspaceId &&
          review.receipt.reviewDigest === review.reviewDigest)),
    "Inconsistent access review receipt",
  );
export type SharingReview = z.infer<typeof nativeSharingReviewSchema>;
export const nativeSharingGrantSchema = z
  .object({
    grantId: identifier,
    workspaceId: identifier,
    schemaRevision: z.number().int().positive(),
    subjectKind: resourceSubjectKindSchema,
    subjectId: identifier,
    revision: z.literal(sharingPolicy.initialGrantRevision),
    policy: nativeSharingPolicySchema,
  })
  .passthrough();
export type SharingGrant = z.infer<typeof nativeSharingGrantSchema>;
export const nativeSharingGrantsSchema = z
  .array(nativeSharingGrantSchema)
  .max(sharingPolicy.maxGrants);
export const nativeSharingRevocationSchema = z
  .object({
    grantId: identifier,
    revision: z.literal(sharingPolicy.revokedGrantRevision),
    status: z.literal(NativeAccessGrantStatus.REVOKED),
    receiptId: identifier,
  })
  .passthrough();
export const nativeSharedTableSchema = z
  .object({
    accountId: identifier,
    datasetId: identifier,
    grantId: identifier,
    label: z.string(),
  })
  .passthrough();
export type SharedTable = z.infer<typeof nativeSharedTableSchema>;
export const nativeSharedTablesSchema = z
  .object({
    items: z.array(nativeSharedTableSchema).max(sharingPolicy.maxDiscoveryRows),
    nextAfterGrant: identifier.nullable(),
  })
  .passthrough();
const sharedFieldSchema = z
  .object({
    id: identifier,
    label: z.string(),
    type: z.string(),
    nullable: z.boolean(),
    unit: z.string().optional(),
    values: z.array(z.string()).optional(),
    maxLength: z.number().int().positive().optional(),
    precision: z.number().int().positive().optional(),
    scale: z.number().int().nonnegative().optional(),
    target: z
      .discriminatedUnion("kind", [
        z.object({ kind: z.literal("DATASET"), datasetId: identifier }).passthrough(),
        z.object({ kind: z.literal("RESOURCE"), resourceKind: z.string() }).passthrough(),
      ])
      .optional(),
  })
  .passthrough();
export const nativeSharedDescriptionSchema = z
  .object({
    profile: z.literal("native-granted-fields-1"),
    datasetId: identifier,
    grantId: identifier,
    schemaRevision: z.number().int().positive(),
    fields: z.array(sharedFieldSchema).max(sharingPolicy.maxFields),
    recordIdFieldId: identifier,
    policy: nativeSharingPolicySchema,
    label: z.string(),
    generation: identifier,
    dataVersion: z.number().int().nonnegative(),
    keysVisible: z.boolean(),
    keyFieldIds: uniqueIds(sharingPolicy.maxFields).optional(),
    readyIndexedFields: uniqueIds(sharingPolicy.maxFields).optional(),
    queryCapabilities: z
      .object({
        methods: z.array(z.string()).optional(),
        predicateFieldTypes: z.array(z.string()).optional(),
        equalityOnlyFieldTypes: z.array(z.string()).optional(),
      })
      .passthrough()
      .optional(),
  })
  .passthrough()
  .refine(
    (description) =>
      description.fields.every((field) => description.policy.readFieldIds.includes(field.id)) &&
      (!description.keysVisible || description.keyFieldIds !== undefined) &&
      (description.keyFieldIds ?? []).every((id) => description.policy.readFieldIds.includes(id)) &&
      (description.readyIndexedFields ?? []).every((id) =>
        description.policy.readFieldIds.includes(id),
      ),
    "Inconsistent granted fields",
  );
export type SharedDescription = z.infer<typeof nativeSharedDescriptionSchema>;
export const nativeAccessActionLabels = {
  READ: "nativeSharing.actionRead",
  HISTORY: "nativeSharing.actionHistory",
  INSERT: "nativeSharing.actionInsert",
  UPDATE: "nativeSharing.actionUpdate",
  DELETE: "nativeSharing.actionDelete",
} as const satisfies Record<NativeAccessAction, string>;
export const nativeAccessReviewLabels = {
  PREPARED: "nativeSharing.reviewPrepared",
  SUCCEEDED: "nativeSharing.reviewSucceeded",
  CANCELLED: "nativeSharing.reviewCancelled",
} as const satisfies Record<z.infer<typeof nativeAccessReviewStatusSchema>, string>;
export const nativeSubjectLabels = {
  USER: "features.user2",
  TEAM: "features.team2",
} as const satisfies Record<ResourceSubjectKind, string>;
export const optionalNativeAccessActions = nativeAccessActionSchema.options.filter(
  (action) => action !== NativeAccessAction.READ,
);
export function parseSharingResponse<T>(schema: z.ZodType<T>, value: unknown): T {
  const result = schema.safeParse(value);
  if (!result.success) throw new Error(t("nativeSharing.invalidResponse"));
  return result.data;
}
export function parseSharingPreparation(
  value: unknown,
): z.infer<typeof nativeSharingPreparationSchema> {
  const result = nativeSharingPreparationSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeSharing.invalidDefinition"));
  return result.data;
}
