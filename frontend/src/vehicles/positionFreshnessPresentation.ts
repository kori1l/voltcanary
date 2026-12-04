import { t, type MessageKey } from "../i18n";
import { PositionFreshness } from "./positionFreshnessContract";

const labels: Record<PositionFreshness, MessageKey> = {
  [PositionFreshness.FRESH]: "vehicles.fresh",
  [PositionFreshness.STALE]: "features.stale",
  [PositionFreshness.NO_DATA]: "devices.noData",
};

export function positionFreshnessLabel(value: PositionFreshness): string {
  return t(labels[value]);
}
