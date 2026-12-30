import type { PositionPoint } from "./src/vehicles/positionApi";
const latestAgeMs = 10000;
export function positionAt(points: PositionPoint[], at: number) {
  for (let i = points.length - 1; i >= 0; i--) {
    const age = at - Date.parse(points[i].recordedAt);
    if (age >= 0) return age <= latestAgeMs ? points[i] : undefined;
  }
}
