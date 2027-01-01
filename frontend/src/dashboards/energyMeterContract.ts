export const EnergyMethod = {
  COUNTER_DELTA: "COUNTER_DELTA",
  POWER_INTEGRAL: "POWER_INTEGRAL",
} as const;
export type EnergyMethod = (typeof EnergyMethod)[keyof typeof EnergyMethod];

export const MeterEventKind = {
  RESET: "RESET",
  ROLLOVER: "ROLLOVER",
  REPLACEMENT: "REPLACEMENT",
} as const;
export type MeterEventKind = (typeof MeterEventKind)[keyof typeof MeterEventKind];
