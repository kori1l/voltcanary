import { useEffect, useState } from "react";
import { t as translate } from "../i18n";
import { readMonitoring } from "./monitoringApi";
import { defaultMonitoring, type MonitoringSettings } from "./monitoringModel";

/** Saved monitoring settings of a vehicle; the defaults apply until they are loaded. */
export function useMonitoringSettings(deviceId: string) {
  const [settings, setSettings] = useState<MonitoringSettings>(defaultMonitoring),
    [settingsError, setSettingsError] = useState<string | null>(null),
    [settingsLoading, setSettingsLoading] = useState(false);
  useEffect(() => {
    setSettings(defaultMonitoring);
    setSettingsError(null);
    if (!deviceId) return;
    const controller = new AbortController();
    setSettingsLoading(true);
    void readMonitoring(deviceId, controller.signal)
      .then(setSettings)
      .catch((err) => {
        if (!controller.signal.aborted)
          setSettingsError(
            err instanceof Error ? err.message : translate("vehicles.settingsUnavailable"),
          );
      })
      .finally(() => {
        if (!controller.signal.aborted) setSettingsLoading(false);
      });
    return () => controller.abort();
  }, [deviceId]);
  return { settings, setSettings, settingsError, settingsLoading };
}
