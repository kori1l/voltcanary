export const OperationalFactKind = {
  CYCLE: "CYCLE",
  DOWNTIME: "DOWNTIME",
  PLANNED_DOWNTIME: "PLANNED_DOWNTIME",
  OBSERVATION: "OBSERVATION",
} as const;
export type OperationalFactKind = (typeof OperationalFactKind)[keyof typeof OperationalFactKind];

export const OperationalFactCompleteness = {
  COMPLETED: "COMPLETED",
  ABORTED: "ABORTED",
  INCOMPLETE: "INCOMPLETE",
} as const;
export type OperationalFactCompleteness =
  (typeof OperationalFactCompleteness)[keyof typeof OperationalFactCompleteness];
