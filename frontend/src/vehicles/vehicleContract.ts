import type { MovementState } from "./monitoringModel";

export const VehicleSection = {
  LIVE: "LIVE",
  HISTORY: "HISTORY",
  ZONES: "ZONES",
} as const;
export type VehicleSection = (typeof VehicleSection)[keyof typeof VehicleSection];

export const VehicleEventType = {
  ENTER: "ENTER",
  EXIT: "EXIT",
  OVERSPEED: "OVERSPEED",
} as const;
export type VehicleEventType = (typeof VehicleEventType)[keyof typeof VehicleEventType];

export const VehicleFeedProvider = {
  HSL: "HSL",
} as const;
export type VehicleFeedProvider = (typeof VehicleFeedProvider)[keyof typeof VehicleFeedProvider];

export const ALL_MOVEMENT_STATES = "ALL";
export type MovementFilter = MovementState | typeof ALL_MOVEMENT_STATES;
