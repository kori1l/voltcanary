export const MlDatasetStatus = {
  DRAFT: "DRAFT",
  VALIDATING: "VALIDATING",
  READY: "READY",
  FAILED: "FAILED",
  ARCHIVED: "ARCHIVED",
  DELETED: "DELETED",
} as const;
export type MlDatasetStatus = (typeof MlDatasetStatus)[keyof typeof MlDatasetStatus];

export const MlDatasetSourceType = {
  INTERNAL_TELEMETRY: "INTERNAL_TELEMETRY",
  EXTERNAL_IMPORT: "EXTERNAL_IMPORT",
  MIXED: "MIXED",
} as const;
export type MlDatasetSourceType = (typeof MlDatasetSourceType)[keyof typeof MlDatasetSourceType];

export const MlTrainingSplitStrategy = {
  TIME_BASED: "TIME_BASED",
  DEVICE_BASED: "DEVICE_BASED",
  RANDOM: "RANDOM",
} as const;
export type MlTrainingSplitStrategy =
  (typeof MlTrainingSplitStrategy)[keyof typeof MlTrainingSplitStrategy];

export interface MlDatasetSummary {
  accountId?: string | null;
  datasetId: string;
  datasetVersionId: string;
  name: string;
  description: string | null;
  sourceType: MlDatasetSourceType;
  version: number;
  status: MlDatasetStatus;
  splitStrategy: MlTrainingSplitStrategy;
  featureConfigVersion: string;
  sourceWindowStart: string | null;
  sourceWindowEnd: string | null;
  createdAt: string;
  readyAt: string | null;
  failureReason: string | null;
  artifactUri: string | null;
  artifactHash: string | null;
  immutableRowReference: string | null;
  dataHash: string | null;
}

export interface MlValidationReport {
  id: string;
  datasetVersionId: string | null;
  importedFileId: string | null;
  acceptedRows: number;
  rejectedRows: number;
  warningCount: number;
  rejectedReasons: Record<string, number>;
  mappingStats: Record<string, number>;
  qualityProfile: Record<string, unknown>;
  summary: string;
  createdAt: string;
}

export interface MlLineage {
  id: string;
  datasetVersionId: string;
  sourceType: MlDatasetSourceType;
  sourceReference: string;
  filterJson: string;
  selectedDevicesJson: string;
  selectedMetricsJson: string;
  sourceWindowStart: string | null;
  sourceWindowEnd: string | null;
  contentHash: string;
}

export interface MlDatasetDetail {
  dataset: MlDatasetSummary;
  validationReports: MlValidationReport[];
  lineage: MlLineage[];
}

export interface MlExternalImportResponse {
  datasetId: string;
  datasetVersionId: string;
  importedFileId: string;
  validationReportId: string;
  contentHash: string;
  acceptedRows: number;
  rejectedRows: number;
  warningCount: number;
  validationMessages: string[];
  importedAt: string;
}

export interface MlInternalDatasetResponse {
  datasetId: string;
  datasetVersionId: string;
  accountId: string;
  version: number;
  status: MlDatasetStatus;
  splitStrategy: MlTrainingSplitStrategy;
  acceptedRows: number;
  rejectedRows: number;
  warningCount: number;
  validationMessages: string[];
  createdAt: string;
  readyAt: string | null;
}
