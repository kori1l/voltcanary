export const RuleDeploymentState = {
  STAGED: "STAGED",
  ACTIVATING: "ACTIVATING",
  ACTIVE: "ACTIVE",
  DRAINING: "DRAINING",
  PAUSED: "PAUSED",
  REVOKED: "REVOKED",
} as const;
export type RuleDeploymentState = (typeof RuleDeploymentState)[keyof typeof RuleDeploymentState];
