import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { DashboardMetadataStatus } from "../../../dashboards/dashboardsApi";
import { useTranslation } from "react-i18next";
import { t as translate } from "../../../i18n";
import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Dialog } from "../../../components/Dialog";
import {
  getDashboard,
  transitionDashboard,
  type DashboardMetadata,
  type DashboardView,
} from "../../../dashboards/dashboardsApi";
import { sessionIdentityRevision } from "../../../api/client";
import { DashboardManagement } from "./DashboardManagement";
import { DashboardSharingSettings } from "./DashboardSharingSettings";
import { updateDashboardMenu, useDashboardMenu } from "../model/dashboardMenuPreferences";

export function DashboardItemActions({
  item,
  actorId,
  onClose,
}: {
  item: DashboardMetadata;
  actorId?: string;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate(),
    menu = useDashboardMenu(actorId);
  const [view, setView] = useState<DashboardView | null>(null),
    [error, setError] = useState<string | null>(null),
    [busy, setBusy] = useState(false),
    [confirm, setConfirm] = useState(false);
  const lock = useRef(false);
  useEffect(() => {
    const controller = new AbortController();
    void getDashboard(item.id, controller.signal)
      .then((value) => {
        if (!controller.signal.aborted) setView(value);
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setError(e instanceof Error ? e.message : translate("features.cannotLoadPermissions"));
      });
    return () => controller.abort();
  }, [item.id]);
  const hidden = menu.hidden.includes(item.id),
    archived = item.status === DashboardMetadataStatus.ARCHIVED;
  async function lifecycle() {
    if (lock.current || !view) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    const identity = sessionIdentityRevision();
    try {
      await transitionDashboard(item.id, view.draftEtag, !archived);
      if (identity === sessionIdentityRevision()) {
        onClose();
        navigate(archived ? `/dashboards/${item.id}` : "/dashboard");
      }
    } catch (e) {
      if (identity === sessionIdentityRevision())
        setError(e instanceof Error ? e.message : t("features.commandFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <Dialog
      title={t("features.manageValue", { value0: item.name })}
      side
      busy={busy}
      onClose={onClose}
    >
      <div className="dashboard-view-settings">
        <section className="dashboard-settings-section">
          <h3>{t("devices.open")}</h3>
          <div className="action-row">
            <Link to={`/dashboards/${item.id}`} onClick={onClose}>
              {t("features.openDashboard")}
            </Link>
            {view?.permissions.includes(DashboardPermission.EDIT) ? (
              <Link to={`/dashboards/${item.id}/edit`} onClick={onClose}>
                {t("features.editDashboard")}
              </Link>
            ) : null}
          </div>
        </section>
        <DashboardManagement
          id={item.id}
          name={item.name}
          published={!!item.publishedRevision && !archived}
          disabled={busy}
          permissions={view?.permissions}
          onDeleted={onClose}
        />
        {view?.permissions.includes(DashboardPermission.MANAGE_SHARING) ? (
          <DashboardSharingSettings id={item.id} />
        ) : null}
        {!archived ? (
          <section className="dashboard-settings-section">
            <h3>{t("features.navigationMenu")}</h3>
            <p className="muted-text">{t("features.thisChoiceAffectsYourMenuOnThisBrowser")}</p>
            <button
              className="ghost-button"
              disabled={!actorId || busy}
              onClick={() => {
                if (actorId)
                  updateDashboardMenu(actorId, (current) => ({
                    ...current,
                    hidden: hidden
                      ? current.hidden.filter((id) => id !== item.id)
                      : [...current.hidden, item.id],
                  }));
              }}
            >
              {hidden ? t("features.showInMenu") : t("features.hideFromMenu")}
            </button>
          </section>
        ) : null}
        {view?.permissions.includes(
          archived ? DashboardPermission.RESTORE : DashboardPermission.ARCHIVE,
        ) ? (
          <section className="dashboard-settings-section">
            <h3>{archived ? t("features.restore") : t("features.archive")}</h3>
            <p className="muted-text">
              {archived
                ? t("features.restoreAccessToTheDashboard")
                : t("features.preservesTheDashboardAndRevisionsYouCanRestoreItLater")}
            </p>
            {confirm ? (
              <div className="action-row">
                <button className="danger-button" disabled={busy} onClick={() => void lifecycle()}>
                  {t("features.confirmArchive")}
                </button>
                <button className="ghost-button" disabled={busy} onClick={() => setConfirm(false)}>
                  {t("components.cancel")}
                </button>
              </div>
            ) : (
              <button
                className="ghost-button"
                disabled={busy}
                onClick={() => (archived ? void lifecycle() : setConfirm(true))}
              >
                {archived ? t("features.restoreDashboard") : t("features.archiveDashboard")}
              </button>
            )}
          </section>
        ) : null}
        {error ? <p role="alert">{error}</p> : null}
      </div>
    </Dialog>
  );
}
