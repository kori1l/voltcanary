import { t } from "../../i18n";
import { useTranslation } from "react-i18next";
import type { ReactNode } from "react";
import { Tabs } from "../../components/Tabs";
export const DeviceDetailsTab = {
  OVERVIEW: "overview",
  TELEMETRY: "telemetry",
  ANALYTICS: "analytics",
  ALERTS: "alerts",
  MAINTENANCE: "maintenance",
  CONFIGURATION: "configuration",
  SIMULATION: "simulation",
  MOVEMENT: "movement",
} as const;
export type DeviceDetailsTab = (typeof DeviceDetailsTab)[keyof typeof DeviceDetailsTab];

const tabs: { value: DeviceDetailsTab; label: string }[] = [
  {
    value: DeviceDetailsTab.OVERVIEW,
    get label() {
      return t("devices.overview");
    },
  },
  {
    value: DeviceDetailsTab.TELEMETRY,
    get label() {
      return t("devices.telemetry");
    },
  },
  {
    value: DeviceDetailsTab.ANALYTICS,
    get label() {
      return t("devices.analytics2");
    },
  },
  {
    value: DeviceDetailsTab.ALERTS,
    get label() {
      return t("app.alerts2");
    },
  },
  {
    value: DeviceDetailsTab.MAINTENANCE,
    get label() {
      return t("app.maintenance2");
    },
  },
  {
    value: DeviceDetailsTab.CONFIGURATION,
    get label() {
      return t("devices.configuration2");
    },
  },
  {
    value: DeviceDetailsTab.SIMULATION,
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
        vehicle
          ? [...tabs, { value: DeviceDetailsTab.MOVEMENT, label: t("devices.movement") }]
          : tabs
      }
      value={activeTab}
      onChange={onChange}
      mobileSelector
    >
      {children}
    </Tabs>
  );
}
