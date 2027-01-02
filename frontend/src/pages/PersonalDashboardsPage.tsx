import { ResourceStatus, useSectionResource } from "../components/useSectionResource";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { DashboardPermission } from "../dashboards/dashboardAccessContract";
import { Trans, useTranslation } from "react-i18next";
import { SidebarToggle } from "../components/NavigationVisibility";
import { useEffect, useEffectEvent, useSyncExternalStore } from "react";
import { Link, Navigate, useLocation, useParams } from "react-router-dom";
import {
  getDashboard,
  getDashboardDraft,
  getDashboardPreferences,
  type DashboardDraft,
  type DashboardPreferences,
  type DashboardView,
} from "../dashboards/dashboardsApi";
import { DashboardCatalog } from "../features/dashboards/components/DashboardCatalog";
import { DashboardEditor } from "../features/dashboards/components/DashboardEditor";
import { DashboardViewer } from "../features/dashboards/components/DashboardViewer";
import { DashboardLayoutSkeleton } from "../features/dashboards/components/DashboardLayoutSkeleton";
import {
  rememberDashboardLayout,
  dashboardLayoutHint,
  forgetDashboardLayout,
} from "../features/dashboards/model/dashboardLayoutCache";
import { codeLabel } from "../shared/codeLabel";
import { DashboardPage } from "./DashboardPage";
import { sessionIdentityRevision, subscribeSession } from "../api/client";
import "../features/dashboards/dashboard.css";
export function PersonalDashboardsPage() {
  useTranslation();
  const identity = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  return <DashboardCatalog key={identity} />;
}
export function PersonalDashboardPage() {
  const { t } = useTranslation();
  const { dashboardId = "" } = useParams();
  const location = useLocation();
  const identity = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  const editing = location.pathname.endsWith("/edit");
  const resource = useSectionResource<{
    view: DashboardView;
    draft: DashboardDraft | null;
    definitionReadyAt: number;
  }>(`dashboard:${dashboardId}:${editing}`);
  const reload = (signal?: AbortSignal) =>
    resource.load(async () => {
      const view = await getDashboard(dashboardId, signal);
      const draft =
        editing && view.permissions.includes(DashboardPermission.EDIT)
          ? await getDashboardDraft(dashboardId, signal)
          : null;
      if (!signal?.aborted && view.definition)
        rememberDashboardLayout(
          dashboardId,
          view.definition,
          new URLSearchParams(location.search).get("screenId"),
        );
      return { view, draft, definitionReadyAt: performance.now() };
    });
  const loadDashboard = useEffectEvent(reload);
  useTriggeredEffect([resource.load, dashboardId, editing], [], () => {
    const controller = new AbortController();
    void loadDashboard(controller.signal);
    return () => controller.abort();
  });
  useEffect(() => {
    if (resource.status === ResourceStatus.NO_ACCESS) forgetDashboardLayout(dashboardId);
  }, [resource.status, dashboardId]);
  if (!resource.data)
    return (
      <section>
        <SidebarToggle />
        <h1>{t("pages.dashboard")}</h1>
        <p role={resource.error ? "alert" : "status"}>
          {resource.error ?? t("pages.loadingAuthorizedDashboard")}
        </p>
        {resource.error ? (
          <button className="ghost-button" onClick={() => void reload()}>
            {t("pages.retryDashboard")}
          </button>
        ) : null}
        <Link to="/dashboards">{t("features.allDashboards")}</Link>
        {!resource.error ? (
          <DashboardLayoutSkeleton hint={dashboardLayoutHint(dashboardId)} />
        ) : null}
      </section>
    );
  const { view, draft } = resource.data;
  if (editing && !draft)
    return (
      <>
        <SidebarToggle />
        <p role="alert">{t("pages.editingIsUnavailableForThisDashboard")}</p>
        <Link to={`/dashboards/${dashboardId}`}>{t("pages.returnToView")}</Link>
      </>
    );
  return editing && draft ? (
    <DashboardEditor
      key={`${identity}:${dashboardId}`}
      metadata={view.dashboard}
      initial={draft}
      permissions={view.permissions}
      definitionReadyAt={resource.data.definitionReadyAt}
    />
  ) : (
    <DashboardViewer
      key={`${identity}:${dashboardId}:${view.dashboard.status}`}
      view={view}
      reload={() => reload()}
    />
  );
}
export function DashboardDefaultPage() {
  const { t } = useTranslation();
  const location = useLocation();
  const overview = new URLSearchParams(location.search).get("overview") === "true";
  const resource = useSectionResource<DashboardPreferences>("dashboard-default");
  useEffect(() => {
    if (!overview) void resource.load(() => getDashboardPreferences());
  }, [overview, resource.load]);
  if (overview)
    return (
      <>
        <Link to="/dashboards">{t("features.allDashboards")}</Link>
        <DashboardPage />
      </>
    );
  if (resource.data?.defaultDashboardId)
    return <Navigate replace to={`/dashboards/${resource.data.defaultDashboardId}`} />;
  if (!resource.data && !resource.error)
    return <p role="status">{t("pages.loadingPersonalDashboardPreference")}</p>;
  return (
    <>
      <p role="status">
        <Trans
          i18nKey="pages.showingSystemOverview2"
          values={{
            value0: resource.error
              ? t("pages.personalDefaultUnavailableValue", { value0: resource.error })
              : resource.data?.fallbackReason
                ? codeLabel(resource.data.fallbackReason)
                : t("pages.noPersonalDefaultSelected"),
          }}
        />
      </p>
      <Link to="/dashboards">{t("pages.chooseOrCreateADashboard")}</Link>
      <DashboardPage />
    </>
  );
}
