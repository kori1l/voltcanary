import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { DashboardMetadataStatus } from "../../../dashboards/dashboardsApi";
import { useTranslation } from "react-i18next";
import { DashboardSharingSettings } from "./DashboardSharingSettings";
import { useState } from "react";
import { Link } from "react-router-dom";
import { Dialog } from "../../../components/Dialog";
import { ReadRefreshControl } from "../../../components/ReadRefresh";
import type { DashboardView, RuntimeContext } from "../../../dashboards/dashboardsApi";
import { DashboardManagement } from "./DashboardManagement";
import { DashboardRuntimeControls } from "./DashboardRuntimeControls";

type Props = {
  view: DashboardView;
  context: RuntimeContext;
  kioskUrl: string;
  refreshInterval: number;
  onInterval: (value: number) => void;
  refreshing: boolean;
  busy: boolean;
  onRefresh: () => void;
  onSaveDefaults: () => void;
  onLifecycle: () => void;
  onClose: () => void;
};
export function DashboardViewerSettings({
  view,
  context,
  kioskUrl,
  refreshInterval,
  onInterval,
  refreshing,
  busy,
  onRefresh,
  onSaveDefaults,
  onLifecycle,
  onClose,
}: Props) {
  const { t } = useTranslation();
  const [section, setSection] = useState(t("features.dataAndTime"));
  const active = !!view.definition && view.dashboard.status === DashboardMetadataStatus.ACTIVE;
  return (
    <Dialog title={t("features.dashboardSettings")} side onClose={onClose}>
      <div className="dashboard-view-settings">
        <nav
          className="dashboard-config-sections"
          aria-label={t("features.dashboardSettingsSections")}
        >
          {[t("features.dataAndTime"), "Refresh", "Manage"].map((name) => (
            <button
              className="ghost-button"
              aria-pressed={section === name}
              onClick={() => setSection(name)}
              key={name}
            >
              {name}
            </button>
          ))}
        </nav>
        {section === "Data and time" ? (
          <section className="dashboard-settings-data">
            <h3>{t("features.dataAndTime")}</h3>
            {active ? (
              <>
                <DashboardRuntimeControls key={JSON.stringify(context)} context={context} />
                <button className="ghost-button" disabled={busy} onClick={onSaveDefaults}>
                  {t("features.savePersonalRuntimeDefaults")}
                </button>
              </>
            ) : (
              <p>{t("features.runtimeFiltersAreAvailableForAnActivePublishedDashboard")}</p>
            )}
          </section>
        ) : null}
        {section === "Refresh" ? (
          <section className="dashboard-settings-section">
            <h3>{t("features.refresh")}</h3>
            {active ? (
              <>
                <ReadRefreshControl interval={refreshInterval} onChange={onInterval} />
                <button className="ghost-button" disabled={refreshing} onClick={onRefresh}>
                  {t("features.refreshEvidence")}
                </button>
                <p className="muted-text">
                  {t("features.automaticRefreshContinuesAfterSettingsCloseAndPausesWhileThe")}
                </p>
              </>
            ) : (
              <p>{t("features.refreshIsAvailableForAnActivePublishedDashboard")}</p>
            )}
          </section>
        ) : null}
        {section === "Manage" ? (
          <>
            <section className="dashboard-settings-section">
              <h3>{t("app.navigation")}</h3>
              <div className="action-row">
                <Link to="/dashboards">{t("features.allDashboards")}</Link>
                {active ? <Link to={kioskUrl}>{t("features.openKiosk")}</Link> : null}
              </div>
            </section>
            <DashboardManagement
              id={view.dashboard.id}
              name={view.dashboard.name}
              published={
                view.dashboard.publishedRevision > 0 &&
                view.dashboard.status === DashboardMetadataStatus.ACTIVE
              }
              disabled={busy}
              permissions={view.permissions}
            />
            {view.permissions.includes(DashboardPermission.MANAGE_SHARING) ? (
              <DashboardSharingSettings id={view.dashboard.id} />
            ) : null}
            {view.permissions.some(
              (permission) =>
                permission === DashboardPermission.ARCHIVE ||
                permission === DashboardPermission.RESTORE,
            ) ? (
              <section className="dashboard-settings-section">
                <h3>
                  {view.dashboard.status === DashboardMetadataStatus.ACTIVE
                    ? t("features.archive")
                    : t("features.restore")}
                </h3>
                <p className="muted-text">
                  {view.dashboard.status === DashboardMetadataStatus.ACTIVE
                    ? t("features.preservesTheDashboardAndRevisionsYouCanRestoreItLater2")
                    : t("features.restoresAccessToThisDashboard")}
                </p>
                <button className="ghost-button" disabled={busy} onClick={onLifecycle}>
                  {view.dashboard.status === DashboardMetadataStatus.ACTIVE
                    ? t("features.archiveDashboard")
                    : t("features.restoreDashboard")}
                </button>
              </section>
            ) : null}
          </>
        ) : null}
      </div>
    </Dialog>
  );
}
