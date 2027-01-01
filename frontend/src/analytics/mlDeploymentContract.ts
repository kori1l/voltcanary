import { z } from "zod";
import { canonicalGuidSchema } from "../shared/protocolSchemas";

export const MlDeploymentMode = {
  SHADOW: "SHADOW",
  CANARY: "CANARY",
  ACTIVE: "ACTIVE",
  DISABLED: "DISABLED",
} as const;
export type MlDeploymentMode = (typeof MlDeploymentMode)[keyof typeof MlDeploymentMode];
export const MlDeploymentScope = {
  SYSTEM: "SYSTEM",
  ACCOUNT: "ACCOUNT",
  DEVICE_TYPE: "DEVICE_TYPE",
  DEVICE: "DEVICE",
} as const;
export type MlDeploymentScope = (typeof MlDeploymentScope)[keyof typeof MlDeploymentScope];
/** Shown as the policy source when no deployment policy applies. */
export const BASELINE_POLICY_SOURCE = "BASELINE";
export const MlPolicyFallbackReason = {
  BASELINE_HEURISTIC_FALLBACK: "BASELINE_HEURISTIC_FALLBACK",
  POLICY_DISABLED: "POLICY_DISABLED",
  ACCOUNT_UNKNOWN: "ACCOUNT_UNKNOWN",
} as const;
export type MlPolicyFallbackReason =
  (typeof MlPolicyFallbackReason)[keyof typeof MlPolicyFallbackReason];

export const mlResolvedPolicySchema = z.object({
  policySource: z.enum(MlDeploymentScope).nullable(),
  policyId: canonicalGuidSchema.nullable(),
  modelVersionId: canonicalGuidSchema.nullable(),
  mode: z.enum(MlDeploymentMode),
  resolvedDeviceType: z.string().nullable(),
  canaryPercent: z.int32().nullable(),
  canaryIncluded: z.boolean().nullable(),
  fallbackEnabled: z.boolean(),
  fallbackReason: z.enum(MlPolicyFallbackReason).nullable(),
});
export type MlResolvedPolicy = z.infer<typeof mlResolvedPolicySchema>;
