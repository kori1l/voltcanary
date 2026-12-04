import { z } from "zod";

export const WorkspaceRole = {
  OWNER: "OWNER",
  MANAGER: "MANAGER",
  MEMBER: "MEMBER",
} as const;
export type WorkspaceRole = (typeof WorkspaceRole)[keyof typeof WorkspaceRole];
export const WorkspaceMemberStatus = { ACTIVE: "ACTIVE", REMOVED: "REMOVED" } as const;
export type WorkspaceMemberStatus =
  (typeof WorkspaceMemberStatus)[keyof typeof WorkspaceMemberStatus];
export const workspaceMemberStateSchema = z.object({
  role: z.enum(WorkspaceRole),
  status: z.enum(WorkspaceMemberStatus),
});
export const assignableWorkspaceRoleSchema = z.enum([WorkspaceRole.MEMBER, WorkspaceRole.MANAGER]);
export type AssignableWorkspaceRole = z.infer<typeof assignableWorkspaceRoleSchema>;
export const workspacePolicy = { maxNameCharacters: 80 } as const;
