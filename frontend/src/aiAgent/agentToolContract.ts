/** Tools whose reviews the console presents in their own way. Other tools use the common review. */
export const AgentTool = {
  CREATE_DEVICE: "CREATE_DEVICE",
  CREATE_NATIVE_TABLE: "CREATE_NATIVE_TABLE",
  UPDATE_VEHICLE_MONITORING: "UPDATE_VEHICLE_MONITORING",
  APPLY_SOURCE_MAPPING: "APPLY_SOURCE_MAPPING",
  CREATE_DASHBOARD: "CREATE_DASHBOARD",
  UPDATE_DASHBOARD_DRAFT: "UPDATE_DASHBOARD_DRAFT",
  CREATE_DATA_SOURCE: "CREATE_DATA_SOURCE",
  CREATE_ALERT_RULE: "CREATE_ALERT_RULE",
  UPDATE_ALERT_RULE: "UPDATE_ALERT_RULE",
  ACKNOWLEDGE_ALERT: "ACKNOWLEDGE_ALERT",
  RESOLVE_ALERT: "RESOLVE_ALERT",
} as const;
export type AgentTool = (typeof AgentTool)[keyof typeof AgentTool];

export const DeviceSetupState = {
  WAITING_FOR_DATA: "WAITING_FOR_DATA",
  TELEMETRY_READY: "TELEMETRY_READY",
} as const;
export type DeviceSetupState = (typeof DeviceSetupState)[keyof typeof DeviceSetupState];

export const ActionSetupStatus = {
  SOURCE_NOT_CONNECTED: "SOURCE_NOT_CONNECTED",
  PRIVATE_DRAFT: "PRIVATE_DRAFT",
} as const;
export type ActionSetupStatus = (typeof ActionSetupStatus)[keyof typeof ActionSetupStatus];

export const ModelProviderAuthType = {
  NONE: "NONE",
  API_KEY: "API_KEY",
} as const;
export type ModelProviderAuthType =
  (typeof ModelProviderAuthType)[keyof typeof ModelProviderAuthType];

export const TransportFeedProvider = {
  HSL_HFP: "HSL_HFP",
} as const;
export type TransportFeedProvider =
  (typeof TransportFeedProvider)[keyof typeof TransportFeedProvider];
