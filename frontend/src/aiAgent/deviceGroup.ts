import { AgentTool } from "./agentToolContract";
import type { MessageKey } from "../i18n";
import type { AgentAction } from "./aiAgentApi";

export const DEVICE_GROUP_INTENT = "CREATE_DEVICE_GROUP";

const SourceSetupStatus = {
  SETTINGS_REQUIRED: "SOURCE_SETTINGS_REQUIRED",
  WAITING_FOR_READING: "SOURCE_WAITING_FOR_READING",
  REJECTED: "SOURCE_REJECTED",
} as const;
export type SourceSetupStatus = (typeof SourceSetupStatus)[keyof typeof SourceSetupStatus];

export const SOURCE_SETUP_TEXT: Record<SourceSetupStatus, MessageKey> = {
  [SourceSetupStatus.SETTINGS_REQUIRED]: "aiAgent.sourceSavedSettingsRequired",
  [SourceSetupStatus.WAITING_FOR_READING]: "aiAgent.sourceSavedWaitingForReading",
  [SourceSetupStatus.REJECTED]: "aiAgent.sourceRejectedDeviceCreated",
};

export function isSourceSetupStatus(value: unknown): value is SourceSetupStatus {
  return typeof value === "string" && Object.keys(SOURCE_SETUP_TEXT).includes(value);
}

/** Several devices or a device with its own source, reviewed and confirmed together. */
export function isDeviceGroup(actions: AgentAction[]) {
  return (
    actions.every((action) => action.tool === AgentTool.CREATE_DEVICE) &&
    (actions.length > 1 || actions.some((action) => "source" in action.parameters))
  );
}
