import { z } from "zod";

export const PositionFreshness = { FRESH: "FRESH", STALE: "STALE", NO_DATA: "NO_DATA" } as const;
export type PositionFreshness = (typeof PositionFreshness)[keyof typeof PositionFreshness];
export const positionFreshnessSchema = z.enum(PositionFreshness);
