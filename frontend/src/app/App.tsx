import { t } from "../i18n";
import { useTranslation } from "react-i18next";
import { Navigate, Route, Routes, useLocation } from "react-router-dom";
import { useSyncExternalStore, type ReactElement } from "react";
import { RouteDelivery } from "./RouteDelivery";
import { isAuthenticated, sessionStatus, subscribeSession } from "../api/client";
import { safeReturnTo } from "./consoleRouteContext";
import { ForgotPasswordPage } from "../pages/ForgotPasswordPage";
import { LoginPage } from "../pages/LoginPage";
import { RegisterPage } from "../pages/RegisterPage";
import { ResetPasswordPage } from "../pages/ResetPasswordPage";
import { VerifyEmailPage } from "../pages/VerifyEmailPage";

const loadLayout = () => import("./AppLayout").then((m) => ({ default: m.AppLayout }));
const loadAlerts = () => import("../pages/AlertsPage").then((m) => ({ default: m.AlertsPage }));
const loadAi = () => import("../pages/AiAgentPage").then((m) => ({ default: m.AiAgentPage }));
const loadAiSettings = () =>
  import("../pages/AiAgentSettingsPage").then((m) => ({ default: m.AiAgentSettingsPage }));
const loadAccount = () => import("../pages/AccountPage").then((m) => ({ default: m.AccountPage }));
const loadDashboard = () =>
  import("../pages/PersonalDashboardsPage").then((m) => ({ default: m.DashboardDefaultPage }));
const loadDashboards = () =>
  import("../pages/PersonalDashboardsPage").then((m) => ({ default: m.PersonalDashboardsPage }));
const loadPersonalDashboard = () =>
  import("../pages/PersonalDashboardsPage").then((m) => ({ default: m.PersonalDashboardPage }));
const loadDevice = () =>
  import("../pages/DeviceDetailsPage").then((m) => ({ default: m.DeviceDetailsPage }));
const loadDeviceVariables = () =>
  import("../pages/DeviceVariablesPage").then((m) => ({ default: m.DeviceVariablesPage }));
const loadDeviceDeletions = () =>
  import("../pages/DeviceDeletionsPage").then((m) => ({ default: m.DeviceDeletionsPage }));
const loadDevices = () => import("../pages/DevicesPage").then((m) => ({ default: m.DevicesPage }));
const loadDataTables = () =>
  import("../pages/DataTablesPage").then((m) => ({ default: m.DataTablesPage }));
const loadVehicles = () =>
  import("../vehicles/VehicleConsole").then((m) => ({ default: m.VehicleConsole }));
const loadSettings = () =>
  import("../pages/SettingsPage").then((m) => ({ default: m.SettingsPage }));
const loadMaintenance = () =>
  import("../maintenance/MaintenanceCalendarPage").then((m) => ({
    default: m.MaintenanceCalendarPage,
  }));
const loadMl = () => import("../pages/MlSettingsPage").then((m) => ({ default: m.MlSettingsPage }));
const loadWorkspaces = () =>
  import("../features/workspaces/WorkspaceManagement").then((m) => ({
    default: m.WorkspaceManagement,
  }));

export function RequireAuth({ children }: { children: ReactElement }) {
  useTranslation();
  const status = useSyncExternalStore(subscribeSession, sessionStatus);
  const location = useLocation();
  const query = new URLSearchParams({
    returnTo: safeReturnTo(`${location.pathname}${location.search}`),
  });
  if (status === "expired") query.set("reason", "expired");
  return status === "authenticated" ? children : <Navigate to={`/login?${query}`} replace />;
}

export function App() {
  useTranslation();
  return <Routes>{appRouteElements()}</Routes>;
}
export function appRouteElements() {
  return (
    <>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/reset-password" element={<ResetPasswordPage />} />
      <Route path="/verify-email" element={<VerifyEmailPage />} />
      <Route
        element={
          <RequireAuth>
            <RouteDelivery load={loadLayout} label={t("app.console")} />
          </RequireAuth>
        }
      >
        <Route path="/" element={<Navigate to="/dashboard" replace />} />
        <Route
          path="/dashboard"
          element={<RouteDelivery load={loadDashboard} label={t("app.dashboard")} />}
        />
        <Route
          path="/dashboards"
          element={<RouteDelivery load={loadDashboards} label={t("app.myDashboards")} />}
        />
        <Route
          path="/dashboards/:dashboardId"
          element={
            <RouteDelivery load={loadPersonalDashboard} label={t("app.personalDashboard")} />
          }
        />
        <Route
          path="/dashboards/:dashboardId/edit"
          element={<RouteDelivery load={loadPersonalDashboard} label={t("app.dashboardEditor")} />}
        />
        <Route
          path="/devices"
          element={<RouteDelivery load={loadDevices} label={t("app.devices")} />}
        />
        <Route
          path="/data"
          element={<RouteDelivery load={loadDataTables} label={t("app.dataTables")} />}
        />
        <Route
          path="/vehicles"
          element={<RouteDelivery load={loadVehicles} label={t("app.vehicles")} />}
        />
        <Route
          path="/maintenance"
          element={<RouteDelivery load={loadMaintenance} label={t("app.maintenance")} />}
        />
        <Route
          path="/devices/deletions"
          element={<RouteDelivery load={loadDeviceDeletions} label={t("app.deletedDevices")} />}
        />
        <Route
          path="/devices/:deviceId"
          element={<RouteDelivery load={loadDevice} label={t("app.deviceDetails")} />}
        />
        <Route
          path="/devices/:deviceId/variables"
          element={<RouteDelivery load={loadDeviceVariables} label={t("app.deviceVariables")} />}
        />
        <Route
          path="/alerts"
          element={<RouteDelivery load={loadAlerts} label={t("app.alerts")} />}
        />
        <Route
          path="/settings"
          element={<RouteDelivery load={loadSettings} label={t("app.settings")} />}
        />
        <Route
          path="/settings/ml"
          element={<RouteDelivery load={loadMl} label={t("app.mlWorkspace")} />}
        />
        <Route
          path="/ai-agent"
          element={<RouteDelivery load={loadAi} label={t("app.aiAgent")} />}
        />
        <Route
          path="/ai-agent/settings"
          element={<RouteDelivery load={loadAiSettings} label={t("app.aiSettings")} />}
        />
        <Route
          path="/account"
          element={<RouteDelivery load={loadAccount} label={t("app.administration")} />}
        />
        <Route
          path="/workspaces"
          element={<RouteDelivery load={loadWorkspaces} label={t("app.workspaces")} />}
        />
      </Route>
      <Route
        path="*"
        element={<Navigate to={isAuthenticated() ? "/devices" : "/login"} replace />}
      />
    </>
  );
}
