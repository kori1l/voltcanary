export const VariableOperation = {
  INPUT: "INPUT",
  CONSTANT: "CONSTANT",
  CONVERT: "CONVERT",
  ADD: "ADD",
  SUBTRACT: "SUBTRACT",
  MULTIPLY: "MULTIPLY",
  DIVIDE: "DIVIDE",
} as const;
export type VariableOperation = (typeof VariableOperation)[keyof typeof VariableOperation];

export const VariableRevisionState = {
  DRAFT: "DRAFT",
  PUBLISHED: "PUBLISHED",
} as const;
export type VariableRevisionState =
  (typeof VariableRevisionState)[keyof typeof VariableRevisionState];

export const VariableOrigin = {
  OBSERVED: "OBSERVED",
  DERIVED: "DERIVED",
} as const;
export type VariableOrigin = (typeof VariableOrigin)[keyof typeof VariableOrigin];

/** Any other evaluation status is a failure code and is shown as received. */
export const VariableEvaluationStatus = {
  OK: "OK",
} as const;
export type VariableEvaluationStatus =
  (typeof VariableEvaluationStatus)[keyof typeof VariableEvaluationStatus];

export const VariableRolloutStatus = {
  PENDING: "PENDING",
  APPLIED: "APPLIED",
  FAILED: "FAILED",
} as const;
export type VariableRolloutStatus =
  (typeof VariableRolloutStatus)[keyof typeof VariableRolloutStatus];

export const VariableCalculationMode = {
  SCALE: "scale",
  EXPRESSION: "expression",
  SAVED: "saved",
} as const;
export type VariableCalculationMode =
  (typeof VariableCalculationMode)[keyof typeof VariableCalculationMode];
