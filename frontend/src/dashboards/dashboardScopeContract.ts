import { z } from "zod";

export const DashboardScopeMode = {
  ALL: "ALL",
  DYNAMIC: "DYNAMIC",
  FIXED: "FIXED",
  UNBOUND: "UNBOUND",
} as const;
export type DashboardScopeMode = (typeof DashboardScopeMode)[keyof typeof DashboardScopeMode];
export const dashboardScopeModeSchema = z.enum(DashboardScopeMode);
export const dashboardScopeStateSchema = z.object({ mode: dashboardScopeModeSchema.nullish() });

const dashboardDefinitionScopesSchema = z.object({
  defaultContext: z.object({ scope: dashboardScopeStateSchema.nullish() }),
  widgets: z.array(z.object({ binding: dashboardScopeStateSchema.nullish() })),
});

/** Validate known scope fields while retaining the original definition and its other contracts. */
export function validateDashboardDefinitionScopes<T>(definition: T): T {
  dashboardDefinitionScopesSchema.parse(definition);
  return definition;
}
