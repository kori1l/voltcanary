import {
  Bell,
  Bot,
  BrainCircuit,
  CalendarDays,
  Car,
  LayoutDashboard,
  Refrigerator,
  Settings,
  Table2,
  Users,
  type LucideIcon,
} from "lucide-react";
import type { MessageKey } from "../i18n";

export const NavigationGroup = {
  Operations: "operations",
  MachineLearning: "ml",
  Personal: "personal",
  Administration: "administration",
} as const;
export type NavigationGroup = (typeof NavigationGroup)[keyof typeof NavigationGroup];
export const navigationGroups = Object.values(NavigationGroup);
export const navigationGroupLabels = {
  operations: "app.operations",
  ml: "app.mlWorkspace",
  personal: "app.personalSettings",
  administration: "app.administration2",
} satisfies Record<NavigationGroup, MessageKey>;

interface NavigationItem {
  to: string;
  label: MessageKey;
  group: NavigationGroup;
  icon: LucideIcon;
  adminOnly?: boolean;
}

export const navigationItems: readonly NavigationItem[] = [
  {
    to: "/dashboards",
    label: "app.dashboards",
    group: NavigationGroup.Operations,
    icon: LayoutDashboard,
  },
  { to: "/devices", label: "app.devices2", group: NavigationGroup.Operations, icon: Refrigerator },
  { to: "/data", label: "app.dataTables2", group: NavigationGroup.Operations, icon: Table2 },
  { to: "/vehicles", label: "app.vehicles2", group: NavigationGroup.Operations, icon: Car },
  {
    to: "/maintenance",
    label: "app.maintenance2",
    group: NavigationGroup.Operations,
    icon: CalendarDays,
  },
  { to: "/alerts", label: "app.alerts2", group: NavigationGroup.Operations, icon: Bell },
  { to: "/settings", label: "app.settings2", group: NavigationGroup.Personal, icon: Settings },
  {
    to: "/settings/ml",
    label: "app.mlWorkspace",
    group: NavigationGroup.MachineLearning,
    icon: BrainCircuit,
  },
  {
    to: "/ai-agent",
    label: "app.aiAgent2",
    group: NavigationGroup.Administration,
    icon: Bot,
    adminOnly: true,
  },
  {
    to: "/ai-agent/settings",
    label: "app.aiSettings2",
    group: NavigationGroup.Administration,
    icon: Settings,
    adminOnly: true,
  },
  {
    to: "/account",
    label: "app.admin",
    group: NavigationGroup.Administration,
    icon: Users,
    adminOnly: true,
  },
];
