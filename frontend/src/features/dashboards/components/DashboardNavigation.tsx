import { LoadFailure } from "../../../components/LoadFailure";
import { DashboardMetadataStatus } from "../../../dashboards/dashboardsApi";
import { useTranslation } from "react-i18next";
import "../dashboard.css";
import { useState, useSyncExternalStore } from "react";
import {
  dashboardCatalogRevision,
  subscribeDashboardCatalog,
} from "../../../dashboards/dashboardCatalogRevision";
import { Link, useLocation } from "react-router-dom";
import { listDashboards, type DashboardMetadata } from "../../../dashboards/dashboardsApi";
import { listTeamDashboards } from "../model/dashboardSharingApi";
import { useDashboardMenu } from "../model/dashboardMenuPreferences";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

export function DashboardNavigation({ actorId }: { actorId?: string }) {
  const { t } = useTranslation();
  const revision = useSyncExternalStore(subscribeDashboardCatalog, dashboardCatalogRevision),
    menu = useDashboardMenu(actorId);
  const location = useLocation();
  const [items, setItems] = useState<DashboardMetadata[]>([]),
    [failed, setFailed] = useState(false),
    [attempt, setAttempt] = useState(0);
  useTriggeredEffect([location.pathname, revision, actorId, attempt], [], () => {
    const controller = new AbortController();
    async function load() {
      try {
        const all: DashboardMetadata[] = [];
        let cursor: string | undefined;
        do {
          const page = await listDashboards(
            DashboardMetadataStatus.ACTIVE,
            cursor,
            controller.signal,
          );
          all.push(...page.items);
          cursor = page.hasNext ? (page.nextCursor ?? undefined) : undefined;
        } while (cursor && !controller.signal.aborted);
        // Personal dashboards stay reachable when only the team list fails.
        const team = await listTeamDashboards(controller.signal).catch(() => null);
        if (!controller.signal.aborted) {
          setItems([...new Map([...all, ...(team ?? [])].map((item) => [item.id, item])).values()]);
          setFailed(team === null);
        }
      } catch {
        if (!controller.signal.aborted) {
          setItems([]);
          setFailed(true);
        }
      }
    }
    void load();
    return () => controller.abort();
  });
  const visible = items
    .filter(
      (item) => item.status === DashboardMetadataStatus.ACTIVE && !menu.hidden.includes(item.id),
    )
    .sort((a, b) => a.name.localeCompare(b.name));
  return menu.collapsed ? null : (
    <nav
      id="dashboard-menu-list"
      className="dashboard-sidebar-items"
      aria-label={t("features.availableDashboards")}
    >
      {visible.map((item) => {
        const active =
          location.pathname === `/dashboards/${item.id}` ||
          location.pathname === `/dashboards/${item.id}/edit`;
        return (
          <Link
            key={item.id}
            to={`/dashboards/${item.id}${item.publishedRevision ? "" : "/edit"}`}
            className={active ? "dashboard-sidebar-link active" : "dashboard-sidebar-link"}
            aria-current={active ? "page" : undefined}
            title={item.name}
          >
            {item.name}
          </Link>
        );
      })}
      {failed ? (
        <>
          <LoadFailure
            message={t("features.someDashboardsDidNotLoad")}
            onRetry={() => setAttempt((value) => value + 1)}
          />
          <Link className="dashboard-sidebar-link" to="/dashboards">
            {t("features.openDashboardList")}
          </Link>
        </>
      ) : null}
    </nav>
  );
}
