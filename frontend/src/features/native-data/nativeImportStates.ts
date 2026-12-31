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

/** Outcome codes with their own explanation. Other codes are shown as received. */
export const ImportOutcomeCode = {
  ROW_LIMIT_REACHED: "ROW_LIMIT_REACHED",
} as const;
export type ImportOutcomeCode = (typeof ImportOutcomeCode)[keyof typeof ImportOutcomeCode];
