import { DataSourceProtocol, DataSourceType } from "../devices/deviceContract";
import { useTranslation } from "react-i18next";
import { t as translate } from "../i18n";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { listDataSources, type DataSource } from "../devices/devicesApi";
import { getPositionEvidence, type PositionEvidence } from "./positionApi";
import { VehicleMap } from "./VehicleMap";

export function VehicleMovementPanel({ deviceId }: { deviceId: string }) {
  const { t } = useTranslation();
  const [sources, setSources] = useState<DataSource[]>([]),
    [source, setSource] = useState(""),
    [minutes, setMinutes] = useState(15);
  const [evidence, setEvidence] = useState<PositionEvidence | null>(null),
    [error, setError] = useState<string | null>(null),
    [loaded, setLoaded] = useState(false);
  useEffect(() => {
    let active = true;
    void listDataSources(deviceId)
      .then((items) => {
        if (active) {
          const gps = items.filter((item) => item.protocol === DataSourceProtocol.REST);
          setSources(gps);
          setSource(gps.length === 1 ? gps[0].externalId : "");
          setLoaded(true);
        }
      })
      .catch((err) => {
        if (active) {
          setError(err instanceof Error ? err.message : translate("features.sourcesUnavailable"));
          setLoaded(true);
        }
      });
    return () => {
      active = false;
    };
  }, [deviceId]);
  useEffect(() => {
    setEvidence(null);
    setError(null);
    if (!source) return;
    let active = true,
      inFlight = false;
    let controller: AbortController | undefined;
    async function refresh() {
      if (!active || inFlight || document.hidden) return;
      inFlight = true;
      controller = new AbortController();
      const now = Date.now();
      try {
        const result = await getPositionEvidence(
          deviceId,
          source,
          new Date(now - minutes * 60000).toISOString(),
          new Date(now).toISOString(),
          controller.signal,
        );
        if (active) {
          setEvidence(result);
          setError(null);
        }
      } catch (err) {
        if (active && !controller.signal.aborted)
          setError(
            err instanceof Error ? err.message : translate("vehicles.gpsRefreshUnavailable"),
          );
      } finally {
        inFlight = false;
      }
    }
    void refresh();
    const interval = setInterval(() => void refresh(), 5000);
    const visibility = () => {
      if (document.hidden) controller?.abort();
      else void refresh();
    };
    document.addEventListener("visibilitychange", visibility);
    return () => {
      active = false;
      controller?.abort();
      clearInterval(interval);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [deviceId, source, minutes]);
  return (
    <section className="panel">
      <div className="vehicle-movement-controls">
        <label>
          {t("vehicles.gpsSource")}{" "}
          <select value={source} onChange={(event) => setSource(event.target.value)}>
            <option value="">{t("vehicles.selectSource")}</option>
            {sources.map((item) => (
              <option key={item.id} value={item.externalId}>
                {item.externalId}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("vehicles.trail")}{" "}
          <select value={minutes} onChange={(event) => setMinutes(Number(event.target.value))}>
            <option value={15}>{t("vehicles.last15Minutes")}</option>
            <option value={60}>{t("vehicles.lastHour")}</option>
            <option value={1440}>{t("features.last24Hours")}</option>
          </select>
        </label>
        <Link to={`/devices/${deviceId}?tab=configuration`}>{t("vehicles.configureSources")}</Link>
        {sources.find((item) => item.externalId === source)?.sourceType ===
        DataSourceType.SIMULATOR ? (
          <Link to={`/devices/${deviceId}?tab=simulation`}>{t("vehicles.openDemoTools")}</Link>
        ) : null}
      </div>
      {error ? (
        <p role="alert">
          {error}
          {evidence ? t("vehicles.previousGpsSnapshotRetainedRefreshFailed") : ""}
        </p>
      ) : null}
      {loaded && !sources.length ? (
        <p>{t("vehicles.noRestGpsSourceAddASourceInConfiguration")}</p>
      ) : null}
      {source ? (
        <div className="vehicle-movement-panel">
          <VehicleMap key={`${deviceId}:${source}:${minutes}`} evidence={evidence} />
        </div>
      ) : null}
    </section>
  );
}
