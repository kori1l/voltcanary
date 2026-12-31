import { t, type MessageKey } from "../../../i18n";
import {
  MlLifecycleAction,
  type MlLifecycleImpact,
} from "../../../analytics/mlLifecycleActionContract";
import type { ConfirmationRequest } from "../../../components/useActionConfirmation";

const commandLabels: Record<MlLifecycleAction, MessageKey> = {
  [MlLifecycleAction.ARCHIVE]: "features.archiveValue2",
  [MlLifecycleAction.DELETE]: "features.deleteValue2",
  [MlLifecycleAction.DISABLE]: "features.disableValue",
  [MlLifecycleAction.APPROVE]: "features.approveValue2",
  [MlLifecycleAction.REJECT]: "features.rejectValue2",
};
const effects: Record<MlLifecycleAction, MessageKey> = {
  [MlLifecycleAction.ARCHIVE]: "features.thisWillArchiveTheSelectedLifecycleRecord",
  [MlLifecycleAction.DELETE]: "features.thisWillDeleteTheSelectedLifecycleRecord",
  [MlLifecycleAction.DISABLE]: "features.thisWillDisableTheSelectedLifecycleRecord",
  [MlLifecycleAction.APPROVE]: "features.thisWillApproveTheSelectedLifecycleRecord",
  [MlLifecycleAction.REJECT]: "features.thisWillRejectTheSelectedLifecycleRecord",
};

/** Name of a lifecycle command, for example "Delete Washer July". */
export function lifecycleCommandLabel(action: MlLifecycleAction, record: string) {
  return t(commandLabels[action], { value0: record });
}

export function requestLifecycleReason(
  confirm: (request: ConfirmationRequest) => Promise<string | null>,
  action: MlLifecycleAction,
  label: string,
  impact?: MlLifecycleImpact,
) {
  return confirm({
    title: lifecycleCommandLabel(action, label),
    object: label,
    impact: impact?.message ?? t(effects[action]),
    dependencies: impact ? formatImpactDependencies(impact) : undefined,
    reasonRequired: true,
  });
}

export function formatImpactDependencies(impact: MlLifecycleImpact) {
  const details = impact.dependencies
    .map((dependency) => {
      const values = Object.entries(dependency.details ?? {})
        .filter(([, value]) => value !== null && value !== "" && value !== undefined)
        .map(([key, value]) => `${humanizeKey(key)} ${String(value)}`)
        .join(", ");
      return values ? `${dependency.type} ${values}` : dependency.type;
    })
    .filter(Boolean);
  return details.length === 0 ? "" : ` (${details.join("; ")})`;
}

function humanizeKey(value: string) {
  const text = value.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase();
  return text.replace(/^./, (match) => match.toUpperCase());
}
