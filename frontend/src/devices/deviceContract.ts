export const DataSourceType = {
  SMART_PLUG: "SMART_PLUG",
  SENSOR: "SENSOR",
  SIMULATOR: "SIMULATOR",
  HOME_ASSISTANT: "HOME_ASSISTANT",
  CSV: "CSV",
  MQTT: "MQTT",
  API: "API",
  SHELLY: "SHELLY",
  TASMOTA: "TASMOTA",
  TUYA: "TUYA",
  CUSTOM: "CUSTOM",
} as const;
export type DataSourceType = (typeof DataSourceType)[keyof typeof DataSourceType];

export const DataSourceProtocol = {
  REST: "REST",
  MQTT: "MQTT",
  CSV: "CSV",
  HTTP_POLLING: "HTTP_POLLING",
  MODBUS_TCP: "MODBUS_TCP",
  OPC_UA: "OPC_UA",
  WEBHOOK: "WEBHOOK",
  HOME_ASSISTANT: "HOME_ASSISTANT",
  VENDOR_API: "VENDOR_API",
} as const;
export type DataSourceProtocol = (typeof DataSourceProtocol)[keyof typeof DataSourceProtocol];

/** The device type catalogue is open; only the types with their own behaviour in the console are named. */
export const BuiltInDeviceType = {
  FRIDGE: "FRIDGE",
  VEHICLE: "VEHICLE",
} as const;
export type BuiltInDeviceType = (typeof BuiltInDeviceType)[keyof typeof BuiltInDeviceType];

export const DeviceDeletionStatus = {
  PENDING: "PENDING",
  COMPLETED: "COMPLETED",
} as const;
export type DeviceDeletionStatus = (typeof DeviceDeletionStatus)[keyof typeof DeviceDeletionStatus];

/** Whether the wizard uses a saved location or creates one with the device. */
export const LocationChoice = { EXISTING: "existing", NEW: "new" } as const;
export type LocationChoice = (typeof LocationChoice)[keyof typeof LocationChoice];
