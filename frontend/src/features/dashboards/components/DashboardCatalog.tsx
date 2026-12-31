import { LoadFailure } from "../../../components/LoadFailure";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import { DashboardMetadataStatus } from "../../../dashboards/dashboardsApi";
import { CatalogTab, catalogTabLabels } from "../model/dashboardUiStates";
import { useTranslation } from "react-i18next";
import { useEffect, useState, useSyncExternalStore, useEffectEvent } from "react";
import { Link } from "react-router-dom";
import { PageHeader } from "../../../components/PageHeader";
import { useSectionResource } from "../../../components/useSectionResource";
import {
  getDashboardPreferences,
  listDashboards,
  type DashboardMetadata,
  type DashboardPreferences,
} from "../../../dashboards/dashboardsApi";
import { Ellipsis } from "lucide-react";
import { me, type MeResponse } from "../../../auth/authApi";
import {
  dashboardCatalogRevision,
  subscribeDashboardCatalog,
} from "../../../dashboards/dashboardCatalogRevision";
import { updateDashboardMenu, useDashboardMenu } from "../model/dashboardMenuPreferences";
import { DashboardItemActions } from "./DashboardItemActions";
import { listTeamDashboards } from "../model/dashboardSharingApi";
import { DashboardCreation } from "./DashboardCreation";

export function DashboardCatalog({ actorId: providedActor }: { actorId?: string } = {}) {
  const { t } = useTranslation();
  const profile = useSectionResource<MeResponse>("dashboard-actor");
  const actorId = providedActor ?? profile.data?.id;
  useEffect(() => {
    if (!providedActor) void profile.load(me);
  }, [providedActor, profile.load]);
  const menu = useDashboardMenu(actorId),
    revision = useSyncExternalStore(subscribeDashboardCatalog, dashboardCatalogRevision);
  const [selected, setSelected] = useState<DashboardMetadata | null>(null);
  const resource = useSectionResource<DashboardMetadata[]>("dashboard-catalog");
  const preferences = useSectionResource<DashboardPreferences>("dashboard-preferences");
  const [tab, setTab] = useState<CatalogTab>(CatalogTab.All);
  const [query, setQuery] = useState("");
  const [sort, setSort] = useState("name");
  const [creating, setCreating] = useState(false);
  async function reload() {
    return resource.load(async () => {
      if (tab === CatalogTab.Team) return listTeamDashboards();
      let cursor: string | undefined;
      const all: DashboardMetadata[] = [];
      do {
        const page = await listDashboards("ALL", cursor);
        all.push(...page.items);
        cursor = page.hasNext ? (page.nextCursor ?? undefined) : undefined;
      } while (cursor);
      return all;
    });
  }
  const loadCatalog = useEffectEvent(reload);
  useTriggeredEffect([resource.load, revision, tab], [preferences.load], () => {
    void loadCatalog();
    void preferences.load(() => getDashboardPreferences());
  });
  const visible = (resource.data ?? [])
    .filter(
      (item) =>
        (tab === CatalogTab.Archived
          ? item.status === DashboardMetadataStatus.ARCHIVED
          : item.status === DashboardMetadataStatus.ACTIVE) &&
        (tab !== CatalogTab.Favorites || preferences.data?.favorites.includes(item.id)) &&
        (tab !== CatalogTab.Hidden || menu.hidden.includes(item.id)) &&
        `${item.name} ${item.description ?? ""}`.toLowerCase().includes(query.toLowerCase()),
    )
    .sort((a, b) =>
      sort === "updated" ? b.updatedAt.localeCompare(a.updatedAt) : a.name.localeCompare(b.name),
    );
  const actions = (
    <div className="action-row dashboard-catalog-actions">
      <button className="primary-button" onClick={() => setCreating(true)}>
        {t("features.newDashboard")}
      </button>
      <button type="button" className="ghost-button" onClick={() => void reload()}>
        {t("features.refreshList")}
      </button>
    </div>
  );
  return (
    <>
      <PageHeader title={t("app.dashboards")} actions={actions} />
      <div className="action-row dashboard-catalog-filters">
        {Object.values(CatalogTab).map((value) => (
          <button
            type="button"
            className="ghost-button"
            aria-pressed={tab === value}
            key={value}
            onClick={() => setTab(value)}
          >
            {t(catalogTabLabels[value])}
          </button>
        ))}
        <Link to="/dashboard?overview=true">{t("features.systemOverview")}</Link>
        <button
          className="ghost-button"
          disabled={!actorId}
          onClick={() => {
            if (actorId)
              updateDashboardMenu(actorId, (current) => ({
                ...current,
                collapsed: !current.collapsed,
              }));
          }}
        >
          {menu.collapsed
            ? t("features.showSidebarDashboards")
            : t("features.hideSidebarDashboards")}
        </button>
      </div>
      <div className="dashboard-toolbar">
        <Link to="/workspaces">{t("features.workspaceResources")}</Link>
        <label>
          {t("features.searchDashboards")}{" "}
          <input
            type="search"
            value={query}
            maxLength={200}
            onChange={(event) => setQuery(event.target.value)}
          />
        </label>
        <label>
          {t("features.sortDashboards")}{" "}
          <select value={sort} onChange={(event) => setSort(event.target.value)}>
            <option value="name">{t("design.name")}</option>
            <option value="updated">{t("features.recentlyUpdated")}</option>
          </select>
        </label>
      </div>
      {resource.error || preferences.error ? (
        <p role="alert">
          {resource.error ?? preferences.error}
          <button
            type="button"
            className="ghost-button"
            onClick={() => {
              void reload();
              void preferences.load(() => getDashboardPreferences());
            }}
          >
            {t("features.retryCatalogAndPreferences")}
          </button>
        </p>
      ) : null}
      {profile.error ? (
        <LoadFailure
          message={t("features.profileDidNotLoad")}
          onRetry={() => void profile.load(me)}
        />
      ) : null}
      {!resource.data ? (
        <p role="status">{t("features.loadingDashboards")}</p>
      ) : visible.length ? (
        <ul className="dashboard-catalog dashboard-catalog-list">
          {visible.map((item) => (
            <li key={item.id}>
              <Link
                to={`/dashboards/${item.id}${!item.publishedRevision && item.status === DashboardMetadataStatus.ACTIVE ? "/edit" : ""}`}
                title={item.description || undefined}
              >
                {item.name}
              </Link>
              <small>
                {item.status === DashboardMetadataStatus.ARCHIVED
                  ? t("features.archived")
                  : item.publishedRevision
                    ? `Published / v${item.publishedRevision}`
                    : t("features.draft")}
                {preferences.data?.defaultDashboardId === item.id ? t("features.default") : ""}
              </small>
              <button
                className="dashboard-menu-icon"
                aria-label={t("features.actionsForValue", { value0: item.name })}
                title={t("features.actionsForValue", { value0: item.name })}
                onClick={() => setSelected(item)}
              >
                <Ellipsis size={18} />
              </button>
            </li>
          ))}
        </ul>
      ) : (
        <p>{t("features.noDashboardsMatchThisViewUseNewDashboardToCreate")}</p>
      )}
      {selected ? (
        <DashboardItemActions item={selected} actorId={actorId} onClose={() => setSelected(null)} />
      ) : null}
      {creating ? <DashboardCreation onClose={() => setCreating(false)} /> : null}
    </>
  );
}
