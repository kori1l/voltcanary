import { useTranslation } from "react-i18next";
import { useState } from "react";
import { useReadRefresh } from "./useReadRefresh";
export function ReadRefresh({
  scope,
  refresh,
}: {
  scope: string;
  refresh: () => Promise<unknown>;
}) {
  useTranslation();
  const [interval, setIntervalMs] = useState(0);
  useReadRefresh({ scope, refresh, interval });
  return <ReadRefreshControl interval={interval} onChange={setIntervalMs} />;
}
export function ReadRefreshControl({
  interval,
  onChange,
}: {
  interval: number;
  onChange: (value: number) => void;
}) {
  const { t } = useTranslation();
  return (
    <label>
      {t("components.readRefresh")}{" "}
      <select
        aria-label={t("components.readRefresh")}
        value={interval}
        onChange={(event) => onChange(Number(event.target.value))}
      >
        <option value={0}>{t("components.off")}</option>
        <option value={5_000}>{t("components.5Seconds")}</option>
        <option value={30_000}>{t("components.30Seconds")}</option>
        <option value={60_000}>{t("components.1Minute")}</option>
        <option value={300_000}>{t("components.5Minutes")}</option>
      </select>
    </label>
  );
}
