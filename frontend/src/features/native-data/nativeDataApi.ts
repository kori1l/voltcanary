import { NATIVE_LANGUAGE_VERSION, NativeDocumentKind } from "./nativeDocumentContract";
import { NativeFieldKind } from "./nativeFieldKind";
import { parseNativeReview, NativeReviewStatus, type Review } from "./nativeReviewContract";
export type { Review } from "./nativeReviewContract";
import {
  nativeSharingGrantsSchema,
  nativeSharingReviewSchema,
  nativeSharingRevocationSchema,
  nativeSharedTablesSchema,
  nativeSharedDescriptionSchema,
  parseSharingResponse,
  parseSharingPreparation,
  type SharingDefinition,
  type SharingReview,
  type SharingGrant,
  type SharedTable,
  type SharedDescription,
} from "./nativeSharingContract";
export type {
  SharingPolicy,
  SharingDefinition,
  SharingReview,
  SharingGrant,
  SharedTable,
  SharedDescription,
} from "./nativeSharingContract";
import {
  nativeImportCapabilitiesSchema,
  nativeImportReviewSchema,
  IMPORT_REVIEW_REVISION,
  type ImportReview,
} from "./nativeImportContract";
export type { ImportReview, SavedImportMapping } from "./nativeImportContract";
import {
  QueryReadMode,
  NATIVE_QUERY_PAGE_ROWS,
  nativeQueryPageSchema,
  nativeTemporalResultSchema,
  nativeTemporalSplitSchema,
} from "./nativeQueryContract";
export type { Page, TemporalMatch, TemporalSegment } from "./nativeQueryContract";
import { HttpStatus } from "../../api/httpStatus";
import { apiRequest, ApiError } from "../../api/client";

export type { ReferenceTarget } from "./nativeReferenceContract";
import type { Field } from "./nativeFieldContract";
export type { Field } from "./nativeFieldContract";
import { parseDatasetDescription, parseHistoricalSchema } from "./nativeDatasetContract";
import type { Literal } from "./nativeLiteralContract";
export type { Literal } from "./nativeLiteralContract";
export type Document = {
  language: typeof NATIVE_LANGUAGE_VERSION;
  kind: NativeDocumentKind;
  spec: Record<string, unknown>;
};
import {
  parseDatasetCapabilities,
  type NativeFilterMethod,
  type QueryCapabilities,
} from "./nativeCapabilityContract";
export type { QueryCapabilities, DatasetCapabilities } from "./nativeCapabilityContract";
export type RowFilter = { fieldId: string; method: NativeFilterMethod; literal?: Literal };
export type Dataset = {
  id: string;
  schemaRevision: number;
  generation: string;
  dataVersion: number;
  readyIndexedFields?: string[];
  queryCapabilities?: QueryCapabilities;
  definition: {
    label: string;
    fields: Field[];
    keyFieldIds: string[];
    systemFields: { recordIdFieldId: string };
  };
  liveQueryReady: boolean;
};
export type Summary = Pick<Dataset, "id" | "schemaRevision"> & { label: string };
export type Row = { recordId: string; recordVersion: string; values: Record<string, Literal> };
export type TemporalSnapshot = { snapshotId: string; expiresAt: string; rowCount: number };
export type HistoryGeneration = {
  generation: string;
  schemaRevision: number;
  status: string;
  firstDataVersion: number;
  lastDataVersion: number;
};
export type HistoricalSchema = {
  recordIdFieldId: string;
  definition: { revision: number; fields: Field[] };
  firstDataVersion: number;
  lastDataVersion: number;
  maxQueryCuts: number;
};
export type ImportChunk = {
  chunkIndex: number;
  rows: { recordId: string; recordVersion: string }[];
};
export type MigrationReview = {
  id: string;
  status: string;
  reviewRevision: number;
  reviewDigest: string | null;
  idempotencyKey: string;
  expiresAt: string;
  fields: { key: string; id: string }[];
  impact?: {
    operation: string;
    blocked: boolean;
    addedFieldIds: string[];
    removedFieldIds: string[];
    changedFieldIds: string[];
    owners: { owner: string; dependencies: { id: string; kind: string; blocking: boolean }[] }[];
  };
  receipt?: { status?: string; schemaRevision: number };
  outcomeCode: string | null;
};
export type SharedTableContext = { workspace: string; table: SharedTable };
export type Language = {
  registry: { registryDigest: string; $defs: Record<string, unknown> };
  nativeQuery: { profile: string };
  ruleExecutionReady: boolean;
};
const post = <T>(path: string, body: unknown) =>
  apiRequest<T>(path, { method: "POST", body: JSON.stringify(body) });
const postReview = (path: string, body: unknown) =>
  post<unknown>(path, body).then(parseNativeReview);
const requestReview = (path: string, options?: Parameters<typeof apiRequest>[1]) =>
  apiRequest<unknown>(path, options).then(parseNativeReview);
export const nativeDataApi = {
  list: (signal?: AbortSignal) => apiRequest<Summary[]>("/data/datasets", { signal }),
  grants: (id: string, signal?: AbortSignal) =>
    apiRequest<unknown>(`${datasetPath(id)}/sharing`, { signal }).then((value) =>
      parseSharingResponse(nativeSharingGrantsSchema, value),
    ),
  prepareSharing: (id: string, definition: SharingDefinition, idempotencyKey: string) =>
    post<unknown>(sharingPath(id), parseSharingPreparation({ definition, idempotencyKey })).then(
      (value) => parseSharingResponse(nativeSharingReviewSchema, value),
    ),
  inspectSharing: (id: string, review: string, signal?: AbortSignal) =>
    apiRequest<unknown>(sharingPath(id, review), { signal }).then((value) =>
      parseSharingResponse(
        nativeSharingReviewSchema.refine(
          (result) =>
            result.reviewId === review && (!result.receipt || result.receipt.datasetId === id),
        ),
        value,
      ),
    ),
  applySharing: (id: string, review: SharingReview) =>
    post<unknown>(`${sharingPath(id, review.reviewId)}/apply`, {
      reviewRevision: review.reviewRevision,
      reviewDigest: review.reviewDigest,
      idempotencyKey: review.idempotencyKey,
    }).then((value) =>
      parseSharingResponse(
        nativeSharingReviewSchema.refine(
          (result) =>
            result.reviewId === review.reviewId &&
            result.grantId === review.grantId &&
            result.reviewDigest === review.reviewDigest &&
            result.receipt?.datasetId === id,
        ),
        value,
      ),
    ),
  revokeSharing: (id: string, grant: SharingGrant, key: string) =>
    post<unknown>(`${datasetPath(id)}/sharing/${encodeURIComponent(grant.grantId)}/revoke`, {
      expectedRevision: grant.revision,
      idempotencyKey: key,
    }).then((value) =>
      parseSharingResponse(
        nativeSharingRevocationSchema.refine((result) => result.grantId === grant.grantId),
        value,
      ),
    ),
  archived: (signal?: AbortSignal) => apiRequest<Summary[]>("/data/datasets/archived", { signal }),
  sharedTables: (workspace: string, after: string | null, signal?: AbortSignal) =>
    apiRequest<unknown>(
      `${workspacePath(workspace)}/datasets${after ? "?afterGrant=" + encodeURIComponent(after) : ""}`,
      { signal },
    ).then((value) => parseSharingResponse(nativeSharedTablesSchema, value)),
  describeShared: (workspace: string, table: SharedTable, signal?: AbortSignal) =>
    apiRequest<unknown>(sharedPath(workspace, table), { signal }).then((value) =>
      parseSharingResponse(
        nativeSharedDescriptionSchema.refine(
          (result) => result.datasetId === table.datasetId && result.grantId === table.grantId,
        ),
        value,
      ),
    ),
  reserveSharedRow: (
    workspace: string,
    table: SharedTable,
    schemaRevision: number,
    idempotencyKey: string,
  ) =>
    postReview(sharedPath(workspace, table, "/mutation-reservations"), {
      schemaRevision,
      idempotencyKey,
    }),
  prepareSharedRow: (
    workspace: string,
    table: SharedTable,
    reservationId: string,
    document: Document,
  ) => postReview(sharedPath(workspace, table, "/mutation-reviews"), { reservationId, document }),
  inspectSharedRow: (workspace: string, table: SharedTable, review: string, signal?: AbortSignal) =>
    requestReview(sharedPath(workspace, table, "/reviews/" + encodeURIComponent(review)), {
      signal,
    }),
  applySharedRow: (workspace: string, table: SharedTable, review: Review, idempotencyKey: string) =>
    postReview(
      sharedPath(workspace, table, "/reviews/" + encodeURIComponent(review.reviewId) + "/apply"),
      {
        reviewRevision: review.revision,
        reviewDigest: review.reviewDigest,
        idempotencyKey,
      },
    ),
  queryShared: (
    workspace: string,
    table: SharedTable,
    description: SharedDescription,
    cursor: string | null,
    signal?: AbortSignal,
    filter?: RowFilter | null,
  ) => {
    const document: Document = {
      language: NATIVE_LANGUAGE_VERSION,
      kind: NativeDocumentKind.QUERY,
      spec: {
        target: { datasetId: table.datasetId, schemaRevision: description.schemaRevision },
        select: description.fields.map((field) => field.id),
        where: queryPredicate(filter),
        order: [{ fieldId: description.recordIdFieldId, direction: "ASC" }],
        limit: NATIVE_QUERY_PAGE_ROWS,
        cursor,
        read: { mode: QueryReadMode.LIVE },
      },
    };
    return apiRequest<unknown>(sharedPath(workspace, table, "/query"), {
      method: "POST",
      body: JSON.stringify({ document }),
      signal,
    }).then(nativeQueryPageSchema.parse);
  },
  language: (signal?: AbortSignal) => apiRequest<Language>("/data/language", { signal }),
  describe: (id: string, signal?: AbortSignal): Promise<Dataset> =>
    apiRequest<unknown>(`/data/datasets/${encodeURIComponent(id)}`, { signal }).then((value) =>
      parseDatasetDescription(value, id),
    ),
  capabilities: (id: string, signal?: AbortSignal) =>
    apiRequest<unknown>(`/data/datasets/${encodeURIComponent(id)}/capabilities`, {
      signal,
    }).then((value) => parseDatasetCapabilities(value, id)),
  reserveCollection: (fieldKeys: string[], key: string) =>
    postReview("/data/review-reservations", {
      kind: NativeDocumentKind.COLLECTION,
      fieldKeys,
      idempotencyKey: key,
    }),
  reserveRow: (dataset: Dataset, key: string) =>
    postReview("/data/review-reservations", {
      kind: NativeDocumentKind.MUTATION,
      target: target(dataset),
      idempotencyKey: key,
    }),
  prepareCollection: (reservationId: string, document: Document) =>
    postReview("/data/dataset-reviews", { reservationId, document }),
  prepareRow: (id: string, reservationId: string, document: Document) =>
    postReview(`/data/datasets/${encodeURIComponent(id)}/mutation-reviews`, {
      reservationId,
      document,
    }),
  inspect: (id: string, signal?: AbortSignal) =>
    requestReview(`/data/reviews/${encodeURIComponent(id)}`, { signal }),
  reconcile: (id: string) => postReview(`/data/reviews/${encodeURIComponent(id)}/reconcile`, {}),
  apply: async (review: Review, key: string) => {
    try {
      return await postReview(`/data/reviews/${encodeURIComponent(review.reviewId)}/apply`, {
        reviewRevision: review.revision,
        reviewDigest: review.reviewDigest,
        idempotencyKey: key,
      });
    } catch (error) {
      if (error instanceof ApiError && error.status === HttpStatus.CONFLICT) {
        const current = await nativeDataApi.inspect(review.reviewId);
        if (current.status === NativeReviewStatus.FAILED) return current;
      }
      throw error;
    }
  },
  query: (
    dataset: Dataset,
    cursor: string | null,
    signal?: AbortSignal,
    filter?: RowFilter | null,
  ) => postQuery(dataset, cursor, signal, filter),
  sealTemporal: (
    dataset: Dataset,
    intervalFieldId: string,
    keyFieldIds: string[],
    shared?: SharedTableContext,
  ) =>
    post<TemporalSnapshot>(tableRoute(dataset.id, "/query-asof-snapshots", shared), {
      document: queryDocument(dataset, null),
      intervalFieldId,
      keyFieldIds,
    }),
  lookupTemporal: (
    dataset: Dataset,
    snapshotId: string,
    intervalFieldId: string,
    keys: { fieldId: string; literal: Literal }[],
    eventTime: string,
    shared?: SharedTableContext,
  ) =>
    post<unknown>(tableRoute(dataset.id, "/query-asof", shared), {
      document: queryDocument(dataset, null, snapshotId),
      intervalFieldId,
      keys,
      eventTime,
    }).then(nativeTemporalResultSchema.parse),
  splitTemporal: (
    dataset: Dataset,
    snapshotId: string,
    intervalFieldId: string,
    keys: { fieldId: string; literal: Literal }[],
    start: string,
    end: string,
    shared?: SharedTableContext,
  ) =>
    post<unknown>(tableRoute(dataset.id, "/query-asof-split", shared), {
      document: queryDocument(dataset, null, snapshotId),
      intervalFieldId,
      keys,
      start,
      end,
    }).then(nativeTemporalSplitSchema.parse),
  importCapabilities: (signal?: AbortSignal) =>
    apiRequest<unknown>("/data/import-capabilities", { signal }).then(
      nativeImportCapabilitiesSchema.parse,
    ),
  uploadImport: (file: File, key: string) =>
    apiRequest<{ id: string; sha256: string }>("/data/import-artifacts", {
      method: "POST",
      body: file,
      headers: { "Content-Type": "application/octet-stream", "Idempotency-Key": key },
    }),
  prepareImport: (id: string, key: string, document: Document) =>
    post<unknown>(importPath(id), { idempotencyKey: key, document }).then(
      nativeImportReviewSchema.parse,
    ),
  inspectImport: (id: string, review: string, signal?: AbortSignal) =>
    apiRequest<unknown>(importPath(id, review), { signal }).then(nativeImportReviewSchema.parse),
  applyImport: (id: string, review: ImportReview) =>
    post<unknown>(`${importPath(id, review.id)}/apply`, {
      reviewRevision: IMPORT_REVIEW_REVISION,
      reviewDigest: review.reviewDigest,
      idempotencyKey: review.typedDiff.idempotencyKey,
    }).then(nativeImportReviewSchema.parse),
  cancelImport: (job: string) =>
    post<unknown>(`/data/jobs/${encodeURIComponent(job)}/cancel`, {}).then(
      nativeImportReviewSchema.parse,
    ),
  importChunks: (job: string, afterChunk: number) =>
    apiRequest<{ chunks: ImportChunk[]; nextAfter: number; hasMore: boolean }>(
      `/data/jobs/${encodeURIComponent(job)}/chunks?afterChunk=${afterChunk}`,
    ),
  reserveMigration: (id: string, fieldKeys: string[], idempotencyKey: string) =>
    post<MigrationReview>(migrationPath(id), { fieldKeys, idempotencyKey }),
  inspectMigration: (id: string, review: string, signal?: AbortSignal) =>
    apiRequest<MigrationReview>(migrationPath(id, review), { signal }),
  prepareMigration: (id: string, review: string, request: unknown) =>
    post<MigrationReview>(`${migrationPath(id, review)}/prepare`, request),
  applyMigration: (id: string, review: MigrationReview) =>
    post<MigrationReview>(`${migrationPath(id, review.id)}/apply`, {
      reviewRevision: review.reviewRevision,
      reviewDigest: review.reviewDigest,
      idempotencyKey: review.idempotencyKey,
    }),
  historyGenerations: (
    id: string,
    after: string | null,
    signal?: AbortSignal,
    shared?: SharedTableContext,
  ) =>
    apiRequest<{ items: HistoryGeneration[]; nextAfterGeneration: string | null }>(
      tableRoute(id, "/history/generations", shared) +
        (shared ? "&" : "?") +
        new URLSearchParams({ limit: "25", ...(after ? { afterGeneration: after } : {}) }),
      { signal },
    ),
  historySchema: (
    id: string,
    generation: string,
    signal?: AbortSignal,
    shared?: SharedTableContext,
  ) =>
    apiRequest<unknown>(
      tableRoute(id, `/history/generations/${encodeURIComponent(generation)}/schema`, shared),
      { signal },
    ).then((value) => parseHistoricalSchema(value, shared?.table.datasetId ?? id)),
  historyPage: (
    id: string,
    generation: string,
    throughDataVersion: number,
    schema: HistoricalSchema,
    cursor: string | null,
    signal?: AbortSignal,
    shared?: SharedTableContext,
  ) => {
    const document: Document = {
      language: NATIVE_LANGUAGE_VERSION,
      kind: NativeDocumentKind.QUERY,
      spec: {
        target: { datasetId: id, schemaRevision: schema.definition.revision },
        select: schema.definition.fields.map((field) => field.id),
        where: { op: "CONST", literal: { type: NativeFieldKind.BOOLEAN, value: true } },
        order: [{ fieldId: schema.recordIdFieldId, direction: "ASC" }],
        limit: NATIVE_QUERY_PAGE_ROWS,
        cursor,
        read: { mode: QueryReadMode.LIVE },
      },
    };
    return apiRequest<unknown>(tableRoute(id, "/history/query", shared), {
      method: "POST",
      body: JSON.stringify({ generation, throughDataVersion, document }),
      signal,
    }).then(nativeQueryPageSchema.parse);
  },
};
const datasetPath = (id: string) => `/data/datasets/${encodeURIComponent(id)}`;
const workspacePath = (workspace: string) => `/data/workspaces/${encodeURIComponent(workspace)}`;
const sharedPath = (workspace: string, table: SharedTable, suffix = "") =>
  `${workspacePath(workspace)}/accounts/${encodeURIComponent(table.accountId)}/datasets/${encodeURIComponent(table.datasetId)}${suffix}?grantId=${encodeURIComponent(table.grantId)}`;
const tableRoute = (id: string, suffix: string, context?: SharedTableContext) =>
  context ? sharedPath(context.workspace, context.table, suffix) : datasetPath(id) + suffix;
const sharingPath = (id: string, review?: string) =>
  `${datasetPath(id)}/sharing-reviews${review ? "/" + encodeURIComponent(review) : ""}`;
const importPath = (id: string, review?: string) =>
  `/data/datasets/${encodeURIComponent(id)}/import-reviews${review ? "/" + encodeURIComponent(review) : ""}`;
const migrationPath = (id: string, review?: string) =>
  `/data/datasets/${encodeURIComponent(id)}/migration-reviews${review ? "/" + encodeURIComponent(review) : ""}`;
export const target = (dataset: Dataset) => ({
  datasetId: dataset.id,
  schemaRevision: dataset.schemaRevision,
});
function postQuery(
  dataset: Dataset,
  cursor: string | null,
  signal?: AbortSignal,
  filter?: RowFilter | null,
) {
  return apiRequest<unknown>(`${datasetPath(dataset.id)}/query`, {
    method: "POST",
    body: JSON.stringify({ document: queryDocument(dataset, cursor, undefined, filter) }),
    signal,
  }).then(nativeQueryPageSchema.parse);
}
function queryDocument(
  dataset: Dataset,
  cursor: string | null,
  snapshotId?: string,
  filter?: RowFilter | null,
): Document {
  return {
    language: NATIVE_LANGUAGE_VERSION,
    kind: NativeDocumentKind.QUERY,
    spec: {
      target: target(dataset),
      select: dataset.definition.fields.map((field) => field.id),
      where: queryPredicate(filter),
      order: [{ fieldId: dataset.definition.systemFields.recordIdFieldId, direction: "ASC" }],
      limit: NATIVE_QUERY_PAGE_ROWS,
      cursor,
      read: snapshotId
        ? { mode: QueryReadMode.SNAPSHOT, snapshotId }
        : { mode: QueryReadMode.LIVE },
    },
  };
}
function queryPredicate(filter?: RowFilter | null) {
  if (!filter) return { op: "CONST", literal: { type: NativeFieldKind.BOOLEAN, value: true } };
  const field = { op: "FIELD", fieldId: filter.fieldId };
  return {
    op: "CALL",
    method: filter.method,
    args: filter.literal ? [field, { op: "CONST", literal: filter.literal }] : [field],
  };
}
