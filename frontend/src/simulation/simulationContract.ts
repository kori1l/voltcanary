export const SimulationProfile = {
  GENERIC_APPLIANCE: "GENERIC_APPLIANCE",
  FRIDGE: "FRIDGE",
  AIR_CONDITIONER: "AIR_CONDITIONER",
  BOILER: "BOILER",
  PUMP: "PUMP",
  HEATER: "HEATER",
  VEHICLE_GPS: "VEHICLE_GPS",
} as const;
export type SimulationProfile = (typeof SimulationProfile)[keyof typeof SimulationProfile];

export const SimulationProtocol = {
  HTTP: "HTTP",
  MQTT: "MQTT",
} as const;
export type SimulationProtocol = (typeof SimulationProtocol)[keyof typeof SimulationProtocol];

/** Presets come from the simulator; only the ones selected by default are named. */
export const DefaultSimulationPreset = {
  NORMAL_OPERATION: "NORMAL_OPERATION",
  CITY_LOOP: "CITY_LOOP",
} as const;
export type DefaultSimulationPreset =
  (typeof DefaultSimulationPreset)[keyof typeof DefaultSimulationPreset];

export const defaultSimulationPreset = (profile: string): DefaultSimulationPreset =>
  profile === SimulationProfile.VEHICLE_GPS
    ? DefaultSimulationPreset.CITY_LOOP
    : DefaultSimulationPreset.NORMAL_OPERATION;
