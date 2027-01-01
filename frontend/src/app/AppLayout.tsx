import { UserRole } from "../auth/identityStates";
import { navigationItems, navigationGroups, navigationGroupLabels } from "./navigation";
import { LanguagePicker } from "../i18n/LanguagePicker";
import { useTranslation } from "react-i18next";
import { Fragment, useEffect, useMemo, useState, useSyncExternalStore } from "react";
import { Link, Outlet, useLocation, useNavigate } from "react-router-dom";
import {
  clearTokens,
  getSessionId,
  sessionIdentityRevision,
  subscribeSession,
} from "../api/client";
import { logout as logoutRequest, me, MeResponse } from "../auth/authApi";
import { AssistantDrawer } from "../aiAgent/AssistantDrawer";
import { Dialog } from "../components/Dialog";
import { DashboardNavigation } from "../features/dashboards/components/DashboardNavigation";
import { OrganizationGuard } from "../features/workspaces/OrganizationGuard";
import { OrganizationSwitcher } from "../features/workspaces/OrganizationSwitcher";
import { BrandLogo } from "../components/BrandLogo";
import { WorkflowDraftProvider } from "../components/WorkflowDraftGuard";
import { TaskEvidenceProvider } from "../aiAgent/taskEvidence";
import { NavigationVisibility, SidebarToggle } from "../components/NavigationVisibility";
import { useTriggeredEffect } from "../components/useTriggeredEffect";

export function AppLayout() {
  useTranslation();
  const identity = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  return (
    <OrganizationGuard key={identity}>
      <WorkflowDraftProvider>
        <TaskEvidenceProvider>
          <AppLayoutScreen />
        </TaskEvidenceProvider>
      </WorkflowDraftProvider>
    </OrganizationGuard>
  );
}
function AppLayoutScreen() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const [navigationOpen, setNavigationOpen] = useState(false);
  const [mobile, setMobile] = useState(window.innerWidth < 768);
  useEffect(() => {
    const resize = () => setMobile(window.innerWidth < 768);
    resize();
    window.addEventListener("resize", resize);
    return () => window.removeEventListener("resize", resize);
  }, []);
  const [sidebarHidden, setSidebarHidden] = useState(false);
  const [profile, setProfile] = useState<MeResponse | null>(null);

  useEffect(() => {
    let mounted = true;
    me()
      .then((currentProfile) => {
        if (mounted) {
          setProfile(currentProfile);
        }
      })
      .catch(() => {
        if (mounted) {
          setProfile(null);
        }
      });

    return () => {
      mounted = false;
    };
  }, []);

  const navigation = useMemo(
    () => navigationItems.filter((item) => !item.adminOnly || profile?.role === UserRole.ADMIN),
    [profile?.role],
  );

  useTriggeredEffect([location.pathname], [], () => {
    setNavigationOpen(false);
    window.scrollTo({ top: 0, left: 0 });
  });

  const activeDestination = navigation
    .filter(
      ({ to }) =>
        location.pathname === to ||
        location.pathname.startsWith(`${to}/`) ||
        (to === "/dashboards" && location.pathname === "/dashboard"),
    )
    .sort((a, b) => b.to.length - a.to.length)[0]?.to;

  async function logout() {
    const sessionId = getSessionId();
    if (sessionId) {
      try {
        await logoutRequest(sessionId);
      } catch {
        // Local logout should still complete if the token was already invalid.
      }
    }
    clearTokens();
    setProfile(null);
    navigate("/login", { replace: true });
  }

  const navigationLinks = (
    <nav aria-label={t("app.mainNavigation")} className="nav">
      {profile && <OrganizationSwitcher actor={profile.id} />}
      {navigationGroups.map((group) => {
        const items = navigation.filter((item) => item.group === group);
        return items.length ? (
          <div className="nav-group" key={group}>
            <span className="nav-group-label">{t(navigationGroupLabels[group])}</span>
            {items.map((item) => {
              const Icon = item.icon;
              return (
                <Fragment key={item.to}>
                  <Link
                    to={item.to}
                    aria-current={
                      item.to === activeDestination &&
                      !(item.to === "/dashboards" && location.pathname.startsWith("/dashboards/"))
                        ? "page"
                        : undefined
                    }
                    className={item.to === activeDestination ? "nav-link active" : "nav-link"}
                  >
                    <Icon size={18} aria-hidden="true" />
                    <span>{t(item.label)}</span>
                  </Link>
                  {item.to === "/dashboards" ? <DashboardNavigation actorId={profile?.id} /> : null}
                </Fragment>
              );
            })}
          </div>
        ) : null;
      })}
    </nav>
  );
  const kiosk =
    /^\/dashboards\/[^/]+$/.test(location.pathname) &&
    new URLSearchParams(location.search).get("kiosk") === "true";
  if (kiosk)
    return (
      <div className="app-shell" style={{ gridTemplateColumns: "minmax(0, 1fr)" }}>
        <a className="skip-link" href="#console-main">
          {t("app.skipToContent")}
        </a>
        <main id="console-main" className="main-content" tabIndex={-1}>
          <Outlet />
        </main>
      </div>
    );

  return (
    <NavigationVisibility.Provider
      value={{
        mobile,
        hidden: mobile ? !navigationOpen : sidebarHidden,
        toggle: () =>
          mobile ? setNavigationOpen((open) => !open) : setSidebarHidden((hidden) => !hidden),
      }}
    >
      <div className={`app-shell${sidebarHidden ? " app-shell-navigation-hidden" : ""}`}>
        <a className="skip-link" href="#console-main">
          {t("app.skipToContent")}
        </a>
        <aside id="console-sidebar" className="sidebar" hidden={sidebarHidden || mobile}>
          <div className="sidebar-heading">
            <BrandLogo />
          </div>
          {navigationLinks}
          <LanguagePicker />
          <button className="ghost-button sidebar-logout" type="button" onClick={logout}>
            {t("app.logout")}
          </button>
        </aside>
        <main id="console-main" className="main-content" tabIndex={-1}>
          {!location.pathname.startsWith("/dashboards/") &&
          !["/vehicles", "/vehicles/"].includes(location.pathname) ? (
            <div className="navigation-restore">
              <SidebarToggle />
            </div>
          ) : null}
          <Outlet />
        </main>
        {mobile && navigationOpen ? (
          <Dialog
            id="console-navigation-drawer"
            title={t("app.navigation")}
            side="left"
            onClose={() => setNavigationOpen(false)}
          >
            <BrandLogo />
            {navigationLinks}
            <LanguagePicker />
            <button
              type="button"
              className="ghost-button sidebar-logout"
              onClick={() => void logout()}
            >
              {t("app.logout")}
            </button>
          </Dialog>
        ) : null}
        <AssistantDrawer />
      </div>
    </NavigationVisibility.Provider>
  );
}
