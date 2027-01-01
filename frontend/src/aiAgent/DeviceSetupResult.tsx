import { DeviceSetupState } from "./agentToolContract";
import { useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import { readDeviceSetup } from "./deviceSetupApi";

export function DeviceSetupResult({
  deviceId,
  initialStatus,
}: {
  deviceId: string;
  initialStatus: string;
}) {
  const { t } = useTranslation();
  const [status, setStatus] = useState(initialStatus),
    [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  async function refresh() {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setError(null);
    try {
      const result = await readDeviceSetup(deviceId, controller.signal);
      if (!controller.signal.aborted) setStatus(result.setupStatus);
    } catch {
      if (!controller.signal.aborted)
        setError(t("aiAgent.unableToVerifyTheSourceTheLastConfirmedResultHas"));
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }
  return (
    <div>
      <p>
        {status === DeviceSetupState.TELEMETRY_READY
          ? t("aiAgent.deviceAndSourceConnectedFreshRealTelemetryReceived")
          : t("aiAgent.deviceAndSourceConnectedWaitingForFreshDataTelemetryDelivery")}
      </p>
      <button type="button" disabled={busy} onClick={() => void refresh()}>
        {t("aiAgent.checkIncomingData")}
      </button>
      {error ? <p role="alert">{error}</p> : null}
    </div>
  );
}
