export const NativeMigrationMode = {
  PRESERVE: "PRESERVE",
  RESET: "RESET",
  ARCHIVE: "ARCHIVE",
} as const;
export type NativeMigrationMode = (typeof NativeMigrationMode)[keyof typeof NativeMigrationMode];

export const NativeMigrationReceiptStatus = {
  ARCHIVED: "ARCHIVED",
} as const;
export type NativeMigrationReceiptStatus =
  (typeof NativeMigrationReceiptStatus)[keyof typeof NativeMigrationReceiptStatus];

/** Outcomes that need a newly prepared review. */
export const NativeMigrationRejection = {
  VALIDATION_STALE: "VALIDATION_STALE",
  REVIEW_EXPIRED: "REVIEW_EXPIRED",
} as const;
export type NativeMigrationRejection =
  (typeof NativeMigrationRejection)[keyof typeof NativeMigrationRejection];
