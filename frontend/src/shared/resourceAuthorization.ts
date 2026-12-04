import { z } from "zod";

export const ResourceAction = {
  DEVICE_READ: "device.read",
  TELEMETRY_READ: "telemetry.read",
  ANALYTICS_READ: "analytics.read",
  INCIDENT_READ: "incident.read",
  INCIDENT_ACK: "incident.ack",
  INCIDENT_RESOLVE: "incident.resolve",
  MAINTENANCE_READ: "maintenance.read",
  MAINTENANCE_WRITE: "maintenance.write",
  ML_READ: "ml.read",
  ML_WRITE: "ml.write",
  TARIFF_READ: "tariff.read",
  TARIFF_WRITE: "tariff.write",
  OPERATIONAL_READ: "operational.read",
  OPERATIONAL_WRITE: "operational.write",
} as const;
export type ResourceAction = (typeof ResourceAction)[keyof typeof ResourceAction];
export const ResourceSubjectKind = { USER: "USER", TEAM: "TEAM" } as const;
export type ResourceSubjectKind = (typeof ResourceSubjectKind)[keyof typeof ResourceSubjectKind];
export const ResourceScopeKind = { DEVICE: "DEVICE", LOCATION: "LOCATION" } as const;
export type ResourceScopeKind = (typeof ResourceScopeKind)[keyof typeof ResourceScopeKind];
export const resourceActionSchema = z.enum(ResourceAction);
export const resourceSubjectKindSchema = z.enum(ResourceSubjectKind);
export const resourceScopeKindSchema = z.enum(ResourceScopeKind);
export const resourceGrantStateSchema = z.object({
  action: resourceActionSchema,
  subjectKind: resourceSubjectKindSchema,
  scopeKind: resourceScopeKindSchema,
});
