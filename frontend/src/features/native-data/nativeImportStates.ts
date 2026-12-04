/** The import lifecycle is separate from dataset generation and schema migration. */
export const NativeImportStatus = {
  PREPARED: "PREPARED",
  REJECTED: "REJECTED",
  EXPIRED: "EXPIRED",
  RUNNING: "RUNNING",
  SUCCEEDED: "SUCCEEDED",
  PARTIAL: "PARTIAL",
  FAILED: "FAILED",
  CANCELLED: "CANCELLED",
} as const;
export type NativeImportStatus = (typeof NativeImportStatus)[keyof typeof NativeImportStatus];
