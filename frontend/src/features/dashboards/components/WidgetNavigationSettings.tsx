import { useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";

/** Selects the page that opens from the widget. */
export function WidgetNavigationSettings({
  navigation,
  deviceId,
  onChange,
}: {
  navigation: DashboardWidget["navigation"];
  deviceId: string;
  onChange: (navigation: DashboardWidget["navigation"]) => void;
}) {
  const { t } = useTranslation();
  return (
    <label>
      {t("features.destination")}{" "}
      <select
        value={navigation.href ?? ""}
        onChange={(event) => onChange(event.target.value ? { href: event.target.value } : {})}
      >
        <option value="">{t("features.none")}</option>
        <option value="/devices">{t("app.devices2")}</option>
        <option value="/alerts">{t("app.alerts2")}</option>
        <option value="/maintenance">{t("app.maintenance2")}</option>
        <option value="/settings/ml">{t("app.mlWorkspace")}</option>
        {deviceId ? (
          <option value={`/devices/${deviceId}`}>{t("features.boundDevice")}</option>
        ) : null}
      </select>
    </label>
  );
}
