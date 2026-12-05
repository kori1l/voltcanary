import type { Dataset } from "../features/native-data/nativeDataApi";
import type {
  SharingDefinition,
  SharingReview,
  SharingGrant,
  SharedDescription,
  SharedTable,
} from "../features/native-data/nativeSharingContract";
export const sharingId = (ordinal: number) =>
  `00000000-0000-0000-0000-${String(ordinal).padStart(12, "0")}`;
export const sharingIds = {
  workspace: sharingId(1),
  subject: sharingId(2),
  field: sharingId(3),
  dataset: sharingId(4),
  grant: sharingId(5),
  review: sharingId(6),
  receipt: sharingId(7),
  generation: sharingId(8),
  account: sharingId(9),
  team: sharingId(10),
};
export const sharingDefinition: SharingDefinition = {
  workspaceId: sharingIds.workspace,
  subject: { kind: "USER", id: sharingIds.subject },
  policy: {
    readFieldIds: [sharingIds.field],
    writeFieldIds: [],
    rows: { mode: "ALL", recordIds: [] },
    actions: ["READ", "HISTORY"],
  },
};
export const sharingReview: SharingReview = {
  reviewId: sharingIds.review,
  grantId: sharingIds.grant,
  status: "PREPARED",
  reviewRevision: 1,
  reviewDigest: "a".repeat(64),
  idempotencyKey: "sharing-request",
  expiresAt: "2099-12-04T00:00:00Z",
  definition: sharingDefinition,
};
export const sharingGrant: SharingGrant = {
  grantId: sharingIds.grant,
  workspaceId: sharingIds.workspace,
  schemaRevision: 1,
  subjectKind: "USER",
  subjectId: sharingIds.subject,
  revision: 1,
  policy: sharingDefinition.policy,
};
export const sharedTable: SharedTable = {
  accountId: sharingIds.account,
  datasetId: sharingIds.dataset,
  grantId: sharingIds.grant,
  label: "Orders",
};
export const sharedDescription: SharedDescription = {
  profile: "native-granted-fields-1",
  datasetId: sharingIds.dataset,
  grantId: sharingIds.grant,
  schemaRevision: 1,
  fields: [{ id: sharingIds.field, label: "Name", type: "TEXT", nullable: false, maxLength: 120 }],
  recordIdFieldId: sharingId(11),
  policy: sharingDefinition.policy,
  label: "Orders",
  generation: sharingIds.generation,
  dataVersion: 0,
  keysVisible: true,
  keyFieldIds: [sharingIds.field],
  readyIndexedFields: [sharingIds.field],
};
export const sharingDataset: Dataset = {
  id: sharingIds.dataset,
  schemaRevision: 1,
  generation: sharingIds.generation,
  dataVersion: 0,
  liveQueryReady: true,
  definition: {
    label: "Orders",
    fields: sharedDescription.fields,
    keyFieldIds: [sharingIds.field],
    systemFields: { recordIdFieldId: sharingId(11) },
  },
};
export const sharingReceipt = {
  receiptId: sharingIds.receipt,
  reviewId: sharingIds.review,
  grantId: sharingIds.grant,
  datasetId: sharingIds.dataset,
  workspaceId: sharingIds.workspace,
  revision: 1 as const,
  reviewDigest: sharingReview.reviewDigest,
};
