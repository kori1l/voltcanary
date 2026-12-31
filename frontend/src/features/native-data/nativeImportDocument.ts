import type { z } from "zod";
import { t } from "../../i18n";
import { target, type Dataset, type Document, type nativeDataApi } from "./nativeDataApi";
import { NATIVE_LANGUAGE_VERSION, NativeDocumentKind } from "./nativeDocumentContract";
import { NativeStorageMode } from "./nativeFieldContract";
import {
  IMPORT_ENCODING,
  ImportFormat,
  INITIAL_IMPORT_MAPPING_REVISION,
  MAX_IMPORT_ROW_BYTES,
  type ImportMode,
  type nativeImportColumnsSchema,
} from "./nativeImportContract";

const IMPORT_CONTRACT_VERSION = "IMPORT/1";
/** The only policies that the import contract supports. */
const EXPLICIT_NULL_POLICY = "SCHEMA_EXPLICIT";
const REJECT_STALE_POLICY = "REJECT_STALE";

type ImportCapabilities = Awaited<ReturnType<typeof nativeDataApi.importCapabilities>>;
type ImportArtifact = Awaited<ReturnType<typeof nativeDataApi.uploadImport>>;

/** Describes the import of one uploaded file into the reviewed version of a table. */
export function importDocument({
  dataset,
  artifact,
  capabilities,
  columns,
  format,
  mode,
  delimiter,
}: {
  dataset: Dataset;
  artifact: ImportArtifact;
  capabilities: ImportCapabilities;
  columns: z.infer<typeof nativeImportColumnsSchema>;
  format: ImportFormat;
  mode: ImportMode;
  delimiter: string;
}): Document {
  const maxBytes = capabilities.maxSourceBytes;
  const rowLimits: Record<ImportMode, number> = {
    ATOMIC_INSERT: capabilities.maxAtomicRows,
    ATOMIC_UPSERT: capabilities.maxAtomicRows,
    STAGED_REPLACE: capabilities.maxReplacementRows,
    CHUNKED_UPSERT: capabilities.maxChunkedRows,
  };
  return {
    language: NATIVE_LANGUAGE_VERSION,
    kind: NativeDocumentKind.IMPORT,
    spec: {
      contractVersion: IMPORT_CONTRACT_VERSION,
      artifactId: artifact.id,
      artifactSha256: artifact.sha256,
      target: target(dataset),
      mappingRevision: INITIAL_IMPORT_MAPPING_REVISION,
      mode,
      columns,
      format:
        format === ImportFormat.CSV
          ? {
              kind: format,
              encoding: IMPORT_ENCODING,
              delimiter,
              header: columns.map((column) => column.sourceColumn),
            }
          : { kind: format, encoding: IMPORT_ENCODING },
      keyFields: dataset.definition.keyFieldIds,
      nullPolicy: EXPLICIT_NULL_POLICY,
      conflictPolicy: REJECT_STALE_POLICY,
      limits: {
        maxRows: rowLimits[mode],
        maxBytes,
        maxRowBytes: Math.min(maxBytes, MAX_IMPORT_ROW_BYTES),
      },
      provenance: { sourceId: artifact.id, description: t("features.dataTableImport") },
      targetPrecondition: {
        mode: NativeStorageMode.NATIVE,
        generation: dataset.generation,
        dataVersion: dataset.dataVersion,
      },
    },
  };
}
