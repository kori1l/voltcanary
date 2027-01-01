import { DataSourceProtocol } from "../devices/deviceContract";
import { useTranslation } from "react-i18next";
import { t as translate } from "../i18n";
import { useEffect, useState } from "react";
import { listDataSources, type DataSource } from "../devices/devicesApi";

export function VehicleSourceSelector({
  deviceId,
  value,
  onChange,
}: {
  deviceId: string;
  value: string;
  onChange: (source: string) => void;
}) {
  const { t } = useTranslation();
  const [sources, setSources] = useState<DataSource[]>([]),
    [error, setError] = useState<string | null>(null);
  useEffect(() => {
    setSources([]);
    setError(null);
    let active = true;
    if (deviceId)
      void listDataSources(deviceId)
        .then((items) => {
          if (active) setSources(items.filter((item) => item.protocol === DataSourceProtocol.REST));
        })
        .catch((err) => {
          if (active)
            setError(err instanceof Error ? err.message : translate("features.sourcesUnavailable"));
        });
    return () => {
      active = false;
    };
  }, [deviceId]);
  return (
    <label>
      {t("vehicles.gpsSource")}{" "}
      <select required value={value} onChange={(event) => onChange(event.target.value)}>
        <option value="">{t("vehicles.selectGpsSource")}</option>
        {sources.map((source) => (
          <option key={source.id} value={source.externalId}>
            {source.externalId}
          </option>
        ))}
      </select>
      {error ? <span role="alert">{error}</span> : null}
    </label>
  );
}
