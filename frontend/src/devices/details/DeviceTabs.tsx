import { t } from "../../i18n";
import { useTranslation } from "react-i18next";
import type { ReactNode } from "react";
import { Tabs } from "../../components/Tabs";
export type DeviceDetailsTab =
  | "overview"
  | "telemetry"
  | "analytics"
  | "alerts"
  | "maintenance"
  | "configuration"
  | "simulation"
  | "movement";

const tabs: { value: DeviceDetailsTab; label: string }[] = [
  {
    value: "overview",
    get label() {
      return t("devices.overview");
    },
  },
  {
    value: "telemetry",
    get label() {
      return t("devices.telemetry");
    },
  },
  {
    value: "analytics",
    get label() {
      return t("devices.analytics2");
    },
  },
  {
    value: "alerts",
    get label() {
      return t("app.alerts2");
    },
  },
  {
    value: "maintenance",
    get label() {
      return t("app.maintenance2");
    },
  },
  {
    value: "configuration",
    get label() {
      return t("devices.configuration2");
    },
  },
  {
    value: "simulation",
    get label() {
      return t("devices.demoTools2");
    },
  },
];

interface DeviceTabsProps {
  activeTab: DeviceDetailsTab;
  onChange: (tab: DeviceDetailsTab) => void;
  children?: ReactNode;
  vehicle?: boolean;
}

export function DeviceTabs({ activeTab, onChange, children, vehicle }: DeviceTabsProps) {
  const { t } = useTranslation();
  return (
    <Tabs
      label={t("devices.deviceSections")}
      items={
        vehicle ? [...tabs, { value: "movement" as const, label: t("devices.movement") }] : tabs
      }
      value={activeTab}
      onChange={onChange}
      mobileSelector
    >
      {children}
    </Tabs>
  );
}
