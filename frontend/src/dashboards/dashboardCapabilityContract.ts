import { z } from "zod";

export const WidgetDataKind = {
  REGISTERED_NUMERIC_METRIC: "REGISTERED_NUMERIC_METRIC",
  RECORDED_VEHICLE_FIELD: "RECORDED_VEHICLE_FIELD",
  DOMAIN_EVIDENCE: "DOMAIN_EVIDENCE",
  OPERATOR_TEXT: "OPERATOR_TEXT",
} as const;
export type WidgetDataKind = (typeof WidgetDataKind)[keyof typeof WidgetDataKind];
export const widgetDataKindSchema = z.enum(WidgetDataKind);

export const DashboardDataFamily = {
  REGISTERED_NUMERIC_METRIC: "REGISTERED_NUMERIC_METRIC",
  RECORDED_VEHICLE_FIELD: "RECORDED_VEHICLE_FIELD",
  DOMAIN_EVIDENCE: "DOMAIN_EVIDENCE",
} as const;
export type DashboardDataFamily = (typeof DashboardDataFamily)[keyof typeof DashboardDataFamily];
export const dashboardDataFamilySchema = z.enum(DashboardDataFamily);

export const CapabilityPurpose = {
  CURRENT: "CURRENT",
  HISTORY: "HISTORY",
  MAP: "MAP",
  DOMAIN: "DOMAIN",
} as const;
export type CapabilityPurpose = (typeof CapabilityPurpose)[keyof typeof CapabilityPurpose];
export const capabilityPurposeSchema = z.enum(CapabilityPurpose);

export const CapabilityReadiness = {
  COMPATIBLE: "COMPATIBLE",
  REQUIRES_CONFIGURATION: "REQUIRES_CONFIGURATION",
} as const;
export type CapabilityReadiness = (typeof CapabilityReadiness)[keyof typeof CapabilityReadiness];
export const capabilityReadinessSchema = z.enum(CapabilityReadiness);

export const CapabilityPeriod = {
  LAST_1_HOUR: "LAST_1_HOUR",
  LAST_6_HOURS: "LAST_6_HOURS",
  LAST_24_HOURS: "LAST_24_HOURS",
  LAST_7_DAYS: "LAST_7_DAYS",
  LAST_30_DAYS: "LAST_30_DAYS",
} as const;
export type CapabilityPeriod = (typeof CapabilityPeriod)[keyof typeof CapabilityPeriod];
export const capabilityPeriodSchema = z.enum(CapabilityPeriod);

export const CapabilityObservationState = {
  UNKNOWN: "UNKNOWN",
  EMPTY: "EMPTY",
  OBSERVED: "OBSERVED",
  MISSING: "MISSING",
} as const;
export type CapabilityObservationState =
  (typeof CapabilityObservationState)[keyof typeof CapabilityObservationState];
export const capabilityObservationStateSchema = z.enum(CapabilityObservationState);

export const CapabilitySourceFreshness = {
  FRESH: "FRESH",
  STALE: "STALE",
  NO_DATA: "NO_DATA",
  UNKNOWN: "UNKNOWN",
} as const;
export type CapabilitySourceFreshness =
  (typeof CapabilitySourceFreshness)[keyof typeof CapabilitySourceFreshness];
export const capabilitySourceFreshnessSchema = z.enum(CapabilitySourceFreshness);

export const CapabilityHistoryState = { UNKNOWN: "UNKNOWN" } as const;
export type CapabilityHistoryState =
  (typeof CapabilityHistoryState)[keyof typeof CapabilityHistoryState];
export const capabilityHistoryStateSchema = z.enum(CapabilityHistoryState);

export const CapabilityValueType = {
  NUMBER: "number",
  BOOLEAN: "boolean",
  STRING: "string",
  COORDINATES: "coordinates",
  DOMAIN_FACTS: "domain-facts",
} as const;
export type CapabilityValueType = (typeof CapabilityValueType)[keyof typeof CapabilityValueType];
export const capabilityValueTypeSchema = z.enum(CapabilityValueType);
