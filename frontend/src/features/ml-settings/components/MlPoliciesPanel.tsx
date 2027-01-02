import { codeLabel } from "../../../shared/codeLabel";
import { useTranslation } from "react-i18next";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import {
  deleteDeploymentPolicy,
  disableDeploymentPolicy,
  previewDeploymentPolicyLifecycle,
} from "../../../analytics/mlDeploymentPoliciesApi";
import { MlPoliciesTab } from "./MlPoliciesTab";
import { type MlFilteredPanelProps, refreshAfterCommand } from "../model/mlWorkspacePanel";

/** Connects the policy tab to deployment policy commands. */
export function MlPoliciesPanel({
  workspace,
  lifecycle,
  pipeline,
  statusFilter,
  onFilterChange,
}: MlFilteredPanelProps) {
  const { t } = useTranslation();
  return (
    <MlPoliciesTab
      onConfirmed={() => workspace.setMessage(t("pages.deploymentPolicySaved"))}
      isLifecyclePending={(id, action) => lifecycle.isPending(`policy:${id}:${action}`)}
      selectedModelId={pipeline.context.modelId}
      selectedDeviceId={pipeline.context.deviceId}
      onModelSelected={(modelId) => pipeline.select({ modelId, policyId: "" })}
      onPolicySelected={(policyId) => pipeline.select({ policyId })}
      policiesAvailable={workspace.dataAvailable.policies}
      models={workspace.models}
      policies={workspace.policies}
      devices={workspace.devices}
      deviceTypes={workspace.deviceTypes}
      statusFilter={statusFilter}
      onFilterChange={async (value) => onFilterChange(value)}
      onChanged={() => refreshAfterCommand(workspace)}
      onLifecycle={async (policy, action) => {
        await lifecycle.execute(
          `policy:${policy.id}:${action}`,
          policy.id,
          action,
          t("pages.policyRecord", { value0: codeLabel(policy.scope) }),
          () => previewDeploymentPolicyLifecycle(policy.id, action),
          (reason) =>
            action === MlLifecycleAction.DISABLE
              ? disableDeploymentPolicy(policy.id, reason)
              : deleteDeploymentPolicy(policy.id, reason),
          action === MlLifecycleAction.DISABLE
            ? t("pages.deploymentPolicyDisabled")
            : t("pages.deploymentPolicyDeleted"),
        );
      }}
      setError={workspace.setError}
    />
  );
}
