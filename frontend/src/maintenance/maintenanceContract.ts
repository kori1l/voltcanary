import { ALL_FILTER } from "../shared/filterValues";
import { z } from "zod";
export const MaintenanceStatus = {
  SCHEDULED: "SCHEDULED",
  ACTIVE: "ACTIVE",
  FINISHED: "FINISHED",
  CANCELLED: "CANCELLED",
} as const;
export type MaintenanceStatus = (typeof MaintenanceStatus)[keyof typeof MaintenanceStatus];
export const maintenanceStatusSchema = z.enum(MaintenanceStatus);
export const maintenanceStateSchema = z.object({ status: maintenanceStatusSchema });
export const maintenanceFilterSchema = z.union([z.literal(ALL_FILTER), maintenanceStatusSchema]);
export type MaintenanceStatusFilter = z.infer<typeof maintenanceFilterSchema>;
export const maintenanceStatusOptions: readonly MaintenanceStatusFilter[] = [
  "all",
  ...Object.values(MaintenanceStatus),
];
export const maintenanceCalendarPolicy = {
  operationPageRows: 100,
  rosterPageRows: 100,
  compactBreakpointPx: 760,
  daysPerWeek: 7,
  selectionDurationHours: 2,
} as const;

export const MaintenanceOutcomeType = {
  CONFIRMED_FAILURE: "CONFIRMED_FAILURE",
  CORRECTIVE_MAINTENANCE: "CORRECTIVE_MAINTENANCE",
  PREVENTIVE_MAINTENANCE: "PREVENTIVE_MAINTENANCE",
  INSPECTION_NORMAL: "INSPECTION_NORMAL",
  FALSE_POSITIVE: "FALSE_POSITIVE",
  SENSOR_FAULT: "SENSOR_FAULT",
  UNRESOLVED_ANOMALY: "UNRESOLVED_ANOMALY",
  UNKNOWN: "UNKNOWN",
} as const;
export type MaintenanceOutcomeType =
  (typeof MaintenanceOutcomeType)[keyof typeof MaintenanceOutcomeType];
export const MaintenanceOutcomeSeverity = {
  LOW: "LOW",
  MEDIUM: "MEDIUM",
  HIGH: "HIGH",
  CRITICAL: "CRITICAL",
} as const;
export type MaintenanceOutcomeSeverity =
  (typeof MaintenanceOutcomeSeverity)[keyof typeof MaintenanceOutcomeSeverity];
export const MaintenanceOutcomeSource = {
  OPERATOR: "OPERATOR",
  TECHNICIAN: "TECHNICIAN",
  IMPORTED: "IMPORTED",
  SYSTEM: "SYSTEM",
} as const;
export type MaintenanceOutcomeSource =
  (typeof MaintenanceOutcomeSource)[keyof typeof MaintenanceOutcomeSource];

export const maintenanceOutcomeTypeSchema = z.enum(MaintenanceOutcomeType);
export const maintenanceOutcomeSeveritySelectionSchema = z.union([
  z.literal(""),
  z.enum(MaintenanceOutcomeSeverity),
]);
export const maintenanceOutcomeStateSchema = z.object({
  outcomeType: maintenanceOutcomeTypeSchema,
  severity: z.enum(MaintenanceOutcomeSeverity).nullable(),
  source: z.enum(MaintenanceOutcomeSource),
});
export const maintenanceOutcomePolicy = {
  defaultConfidence: 1,
  millisecondsPerMinute: 60_000,
  localDateTimeLength: 19,
} as const;
