import { z } from "zod";
import { apiRequest } from "../../api/client";
import { WorkspaceRole } from "./workspaceContract";

export enum OrganizationCapability {
  Equipment = "EQUIPMENT",
  Sources = "SOURCES",
  Dashboards = "DASHBOARDS",
  Rules = "RULES",
  Delivery = "DELIVERY",
}

const binding = z.object({
  accountId: z.string().uuid(),
  name: z.string(),
  membership: z.object({
    workspaceId: z.string().uuid(),
    userId: z.string().uuid(),
    role: z.enum(WorkspaceRole),
  }),
});
export type OrganizationBinding = z.infer<typeof binding>;
const organizationPath = (id: string) => `/workspaces/${id}/resource-accounts/organization`;

export async function organization(id: string, signal?: AbortSignal) {
  const result = binding.parse(await apiRequest(organizationPath(id), { signal }));
  if (result.membership.workspaceId !== id) throw new RangeError();
  return result;
}

export function provisionOrganization(id: string, name: string) {
  return apiRequest(organizationPath(id), {
    method: "PUT",
    body: JSON.stringify({ name, reviewed: true }),
  });
}

export async function permissions(id: string, member: string, signal: AbortSignal) {
  return z
    .array(z.nativeEnum(OrganizationCapability))
    .parse(await apiRequest(`${organizationPath(id)}/permissions/${member}`, { signal }));
}

export function replacePermissions(
  id: string,
  member: string,
  capabilities: OrganizationCapability[],
) {
  return apiRequest(`${organizationPath(id)}/permissions/${member}`, {
    method: "PUT",
    body: JSON.stringify({ capabilities, reviewed: true }),
  });
}
