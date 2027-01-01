import { useEffect, useState } from "react";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { t as translate } from "../i18n";
import { fleetPositions, type VehicleTarget } from "./monitoringApi";
import type { LatestPosition } from "./positionApi";

const REFRESH_INTERVAL_MS = 5000;

/** Latest positions of the fleet, refreshed while they are live and the page is visible. */
export function useFleetPositions(targets: VehicleTarget[], live: boolean) {
  const [positions, setPositions] = useState<LatestPosition[]>([]);
  const [error, setError] = useState<string | null>(null);
  useTriggeredEffect([targets], [], () => {
    setPositions([]);
    setError(null);
  });
  useEffect(() => {
    if (!targets.length) return;
    let active = true,
      inFlight = false;
    let controller: AbortController | undefined;
    async function refresh() {
      if (inFlight || !active || document.hidden || !live) return;
      inFlight = true;
      controller = new AbortController();
      try {
        const result = await fleetPositions(targets, controller.signal);
        if (active) {
          setPositions(result);
          setError(null);
        }
      } catch (err) {
        if (active && !controller.signal.aborted)
          setError(err instanceof Error ? err.message : translate("vehicles.fleetRefreshFailed"));
      } finally {
        inFlight = false;
      }
    }
    void refresh();
    const timer = setInterval(() => void refresh(), REFRESH_INTERVAL_MS),
      visibility = () => {
        if (document.hidden) controller?.abort();
        else void refresh();
      };
    document.addEventListener("visibilitychange", visibility);
    return () => {
      active = false;
      controller?.abort();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [targets, live]);
  return { positions, error, setError };
}
