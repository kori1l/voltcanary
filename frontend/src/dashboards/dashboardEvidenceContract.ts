export const WidgetEvidenceKind = {
  POSITIONS: "POSITIONS",
  COUNT: "COUNT",
  VALUE: "VALUE",
  SERIES: "SERIES",
  SUMMARY: "SUMMARY",
  ENERGY: "ENERGY",
  ENERGY_RANKING: "ENERGY_RANKING",
  COST: "COST",
  OPERATIONS: "OPERATIONS",
  QUALITY: "QUALITY",
  RISK: "RISK",
  PREDICTION: "PREDICTION",
  INCIDENTS: "INCIDENTS",
  MAINTENANCE: "MAINTENANCE",
  MATRIX: "MATRIX",
  NOTE: "NOTE",
  CONFIGURED_RECORDS: "CONFIGURED_RECORDS",
  RULE_WINDOW_RESULT: "RULE_WINDOW_RESULT",
} as const;
export type WidgetEvidenceKind = (typeof WidgetEvidenceKind)[keyof typeof WidgetEvidenceKind];

export const EvidenceCoverage = {
  COMPLETE: "COMPLETE",
  PARTIAL: "PARTIAL",
  UNKNOWN: "UNKNOWN",
  MIXED_CURRENCY: "MIXED_CURRENCY",
} as const;
export type EvidenceCoverage = (typeof EvidenceCoverage)[keyof typeof EvidenceCoverage];

export const DashboardErrorCode = {
  NO_ACCESS: "NO_ACCESS",
} as const;
export type DashboardErrorCode = (typeof DashboardErrorCode)[keyof typeof DashboardErrorCode];

/** Only the time basis that hides the time settings is named. */
export const WidgetTimeBasis = {
  NONE: "NONE",
} as const;
export type WidgetTimeBasis = (typeof WidgetTimeBasis)[keyof typeof WidgetTimeBasis];

export const PredictionSort = {
  RISK_DESC: "RISK_DESC",
} as const;
export type PredictionSort = (typeof PredictionSort)[keyof typeof PredictionSort];

export const EvidenceReducer = {
  RAW: "RAW",
  AVG: "AVG",
  MIN: "MIN",
  MAX: "MAX",
  MEAN: "MEAN",
  P95: "P95",
} as const;
export type EvidenceReducer = (typeof EvidenceReducer)[keyof typeof EvidenceReducer];

/** Identifier of the group that collects energy without a location. */
export const UNASSIGNED_LOCATION_ID = "UNASSIGNED";
