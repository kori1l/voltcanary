import { WidgetType } from "../../../dashboards/dashboardQueriesApi";
import { isOneOf } from "../../../shared/valueMembership";
import { ResourceStatus } from "../../../components/useSectionResource";
import { LoadFailure } from "../../../components/LoadFailure";
import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import {
  DashboardMetadataStatus,
  getDashboardPreferences,
  saveDashboardPreferences,
  transitionDashboard,
  type DashboardView,
} from "../../../dashboards/dashboardsApi";
import { Trans, useTranslation } from "react-i18next";
import { useDashboardRefreshPreference } from "../model/useDashboardRefreshPreference";
import { useCallback, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { SidebarToggle } from "../../../components/NavigationVisibility";
import { Dialog } from "../../../components/Dialog";
import { Settings2 } from "lucide-react";
import { useReadRefresh } from "../../../components/useReadRefresh";
import { useConsoleQuery } from "../../../app/useConsoleQuery";
import { useDashboardQuery } from "../../../dashboards/useDashboardQuery";
import { DashboardViewerSettings } from "./DashboardViewerSettings";
import { DashboardCanvas } from "./DashboardCanvas";
import { runtimeFromUrl } from "./DashboardRuntimeControls";
import { dashboardScreens, screenDefinition } from "../model/dashboardScreens";
import { DashboardScreenNavigation } from "./DashboardScreenNavigation";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

export function DashboardViewer({
  view,
  reload,
}: {
  view: DashboardView;
  reload: () => Promise<unknown>;
}) {
  const { t } = useTranslation();
  const query = useConsoleQuery();
  const kiosk = query.params.get("kiosk") === "true";
  const definition = view.definition;
  const [screenToolbar, setScreenToolbar] = useState<HTMLDivElement | null>(null);
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [refreshInterval, setRefreshInterval] = useDashboardRefreshPreference(
    view.dashboard.id,
    definition?.widgets.some((widget) =>
      isOneOf(widget.type, [
        WidgetType.VEHICLE_MAP,
        WidgetType.VEHICLE_VALUE,
        WidgetType.VEHICLE_TIMELINE,
      ]),
    ) ?? false,
  );
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState("");
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [personalContext, setPersonalContext] = useState<
    import("../../../dashboards/dashboardsApi").RuntimeContext | null
  >(null);
  const [personalFiltersFailed, setPersonalFiltersFailed] = useState(false);
  const [preferencesAttempt, setPreferencesAttempt] = useState(0);
  useTriggeredEffect([view.dashboard.id, preferencesAttempt], [], () => {
    let active = true;
    setPersonalFiltersFailed(false);
    void getDashboardPreferences()
      .then((preferences) => {
        if (active && Object.keys(preferences.defaultContext ?? {}).length)
          setPersonalContext(preferences.defaultContext);
      })
      .catch(() => {
        if (active) setPersonalFiltersFailed(true);
      });
    return () => {
      active = false;
    };
  });
  const [visible, setVisible] = useState<string[]>([]);
  const onVisible = useCallback(
    (ids: string[]) => setVisible((prior) => (prior.join(",") === ids.join(",") ? prior : ids)),
    [],
  );
  const context = runtimeFromUrl(query.params, personalContext ?? definition?.defaultContext ?? {});
  const screens = definition ? dashboardScreens(definition) : [],
    requestedScreen = query.params.get("screenId"),
    active = screens.find((screen) => screen.id === requestedScreen) ?? screens[0];
  const canvas = definition && active ? screenDefinition(definition, active.id) : null;
  const activeVisible = visible.filter((id) => active?.widgetIds.includes(id));
  const evidence = useDashboardQuery(
    view.dashboard.id,
    { revision: view.revision, runtimeContext: context, widgetIds: activeVisible },
    !!canvas &&
      view.dashboard.status === DashboardMetadataStatus.ACTIVE &&
      activeVisible.length > 0,
    active?.id,
  );
  useReadRefresh({
    scope: `dashboard:${view.dashboard.id}:${JSON.stringify(context)}`,
    refresh: evidence.refresh,
    interval: refreshInterval,
  });
  const kioskParams = new URLSearchParams(query.params);
  kioskParams.set("kiosk", "true");
  async function saveRuntimeDefaults() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    try {
      const preferences = await getDashboardPreferences();
      await saveDashboardPreferences({ ...preferences, defaultContext: context });
      setMessage(t("features.personalRuntimeDefaultsSaved"));
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.preferenceFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function lifecycle() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    try {
      await transitionDashboard(
        view.dashboard.id,
        view.draftEtag,
        view.dashboard.status === DashboardMetadataStatus.ACTIVE,
      );
      setConfirm(false);
      await reload();
      setFiltersOpen(false);
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.lifecycleCommandFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="dashboard-viewer">
      <header className="dashboard-workspace-header">
        <div className="dashboard-workspace-title">
          {!kiosk ? <SidebarToggle /> : null}
          <h1>{view.dashboard.name}</h1>
          <div ref={setScreenToolbar} className="dashboard-screen-slot" />
          <span className="dashboard-save-state">
            <Trans i18nKey="features.v4" values={{ value0: view.revision }} />
          </span>
        </div>
        {kiosk ? (
          <p>{t("features.authenticatedReadOnlyKiosk")}</p>
        ) : (
          <div className="dashboard-header-links">
            {view.permissions.includes(DashboardPermission.EDIT) ? (
              <Link
                to={`/dashboards/${view.dashboard.id}/edit${active ? `?screenId=${active.id}` : ""}`}
              >
                {t("features.editDraft")}
              </Link>
            ) : null}
            <button
              className="ghost-button"
              aria-label={t("features.dashboardSettings")}
              title={t("features.dashboardSettings")}
              onClick={() => setFiltersOpen(true)}
            >
              <Settings2 size={18} />
            </button>
          </div>
        )}
      </header>
      {message ? <p role="status">{message}</p> : null}
      {personalFiltersFailed ? (
        <LoadFailure
          message={t("features.personalFiltersDidNotLoad")}
          onRetry={() => setPreferencesAttempt((value) => value + 1)}
        />
      ) : null}
      {error ? (
        <p role="alert">
          {error}
          <button
            className="ghost-button"
            onClick={() =>
              void reload().then(() => {
                setError(null);
                setConfirm(false);
              })
            }
          >
            {t("features.reloadDashboardBeforeRetry")}
          </button>
        </p>
      ) : null}
      {!definition ? (
        <p>{t("features.thisDashboardIsAPrivateDraftConfigureAndPreviewIt")}</p>
      ) : view.dashboard.status === DashboardMetadataStatus.ARCHIVED ? (
        <p>{t("features.archivedDashboardRestoreItToResumeAuthorizedEvidenceReads")}</p>
      ) : (
        <>
          {evidence.error ? (
            <p role="alert">
              <Trans
                i18nKey="features.connectivityOrEvidenceReadFailed2"
                values={{
                  value0: evidence.error,
                  value1:
                    evidence.status === ResourceStatus.STALE
                      ? t("features.retainedEvidenceIsStale")
                      : t("features.noEvidenceAvailable"),
                }}
              />
            </p>
          ) : null}
          <p
            className={kiosk || evidence.status === ResourceStatus.STALE ? "muted-text" : "sr-only"}
            role="status"
          >
            <Trans
              i18nKey="features.snapshot"
              values={{
                value0: evidence.data?.asOf ?? t("features.unavailable3"),
                value1: evidence.data?.cached ? t("features.cachedSnapshot") : "",
              }}
            />
          </p>
          {requestedScreen && active?.id !== requestedScreen ? (
            <p role="status">
              <Trans
                i18nKey="features.requestedScreenIsUnavailableShowing2"
                values={{ value0: active?.title }}
              />
            </p>
          ) : null}
          {active && canvas ? (
            <DashboardScreenNavigation
              definition={definition}
              activeId={active.id}
              onSelect={(screenId) => query.update({ screenId })}
              toolbarTarget={screenToolbar}
            >
              <h2 className="sr-only">{active.title}</h2>
              <DashboardCanvas
                definition={canvas}
                panels={evidence.data?.panels ?? []}
                stale={evidence.status === ResourceStatus.STALE}
                onRetry={() => void evidence.refresh()}
                onVisible={onVisible}
              />
            </DashboardScreenNavigation>
          ) : null}
        </>
      )}
      {!kiosk && filtersOpen ? (
        <DashboardViewerSettings
          view={view}
          context={context}
          kioskUrl={`/dashboards/${view.dashboard.id}?${kioskParams}`}
          refreshInterval={refreshInterval}
          onInterval={setRefreshInterval}
          refreshing={evidence.refreshing}
          busy={busy}
          onRefresh={() => void evidence.refresh()}
          onSaveDefaults={() => void saveRuntimeDefaults()}
          onLifecycle={() => setConfirm(true)}
          onClose={() => setFiltersOpen(false)}
        />
      ) : null}
      {confirm ? (
        <Dialog
          title={
            view.dashboard.status === DashboardMetadataStatus.ACTIVE
              ? t("features.archiveDashboard")
              : t("features.restoreDashboard")
          }
          busy={busy}
          onClose={() => setConfirm(false)}
        >
          <p>
            {view.dashboard.status === DashboardMetadataStatus.ACTIVE
              ? t("features.archivePreservesThisDashboardAndItsRevisionsClearsFavoritesAnd")
              : t("features.restoreRetainsThisIdSetThePersonalDefaultAgainExplicitly")}
          </p>
          <button className="primary-button" disabled={busy} onClick={() => void lifecycle()}>
            <Trans
              i18nKey="features.confirm2"
              values={{
                value0:
                  view.dashboard.status === DashboardMetadataStatus.ACTIVE
                    ? t("features.archive2")
                    : t("features.restore2"),
              }}
            />
          </button>
        </Dialog>
      ) : null}
    </div>
  );
}
