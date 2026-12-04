import { z } from "zod";

/** Grantable sharing capabilities are separate from owner-only view permissions. */
export const DashboardCapability = {
  VIEW: "VIEW",
  EDIT: "EDIT",
  PUBLISH: "PUBLISH",
  MANAGE_SHARING: "MANAGE_SHARING",
  ARCHIVE: "ARCHIVE",
  COPY: "COPY",
  HISTORY: "HISTORY",
  EXPORT: "EXPORT",
} as const;
export type DashboardCapability = (typeof DashboardCapability)[keyof typeof DashboardCapability];
export const DashboardPermission = {
  VIEW: "view",
  EDIT: "edit",
  PUBLISH: "publish",
  MANAGE_SHARING: "manage_sharing",
  ARCHIVE: "archive",
  COPY: "copy",
  HISTORY: "history",
  EXPORT: "export",
  DELETE: "delete",
  RESTORE: "restore",
} as const;
export type DashboardPermission = (typeof DashboardPermission)[keyof typeof DashboardPermission];
export const DashboardRecipientKind = { USER: "USER", TEAM: "TEAM" } as const;
export type DashboardRecipientKind =
  (typeof DashboardRecipientKind)[keyof typeof DashboardRecipientKind];
export const dashboardRecipientKindSchema = z.enum(DashboardRecipientKind);
export const dashboardAudienceEntrySchema = z.object({
  subjectId: z.string(),
  subjectKind: dashboardRecipientKindSchema,
  capabilities: z.array(z.enum(DashboardCapability)),
});
export const dashboardAudienceStateSchema = z.object({
  audience: z.array(dashboardAudienceEntrySchema),
});
export const dashboardViewPermissionsSchema = z.object({
  permissions: z.array(z.enum(DashboardPermission)),
});
