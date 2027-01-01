export const ApprovalGateStatus = {
  PASSED: "PASSED",
  NEEDS_REVIEW: "NEEDS_REVIEW",
  /** Set by the console when a model has no gate evaluation. */
  UNAVAILABLE: "UNAVAILABLE",
} as const;
export type ApprovalGateStatus = (typeof ApprovalGateStatus)[keyof typeof ApprovalGateStatus];
