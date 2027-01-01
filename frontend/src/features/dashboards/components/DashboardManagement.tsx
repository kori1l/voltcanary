import { LoadFailure } from "../../../components/LoadFailure";
import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Dialog } from "../../../components/Dialog";
import { DashboardDeletion } from "./DashboardDeletion";
import {
  commandKey,
  copyDashboard,
  getDashboardPreferences,
  saveDashboardPreferences,
  type DashboardPreferences,
} from "../../../dashboards/dashboardsApi";
import { exportDashboardTemplate } from "../model/dashboardSharingApi";
import { sessionIdentityRevision } from "../../../api/client";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
export function DashboardManagement({
  id,
  name,
  published,
  disabled = false,
  permissions,
  onDeleted,
}: {
  id: string;
  name: string;
  published: boolean;
  disabled?: boolean;
  permissions?: DashboardPermission[];
  onDeleted?: () => void;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate(),
    [preferences, setPreferences] = useState<DashboardPreferences | null>(null),
    [copyOpen, setCopyOpen] = useState(false),
    [copyName, setCopyName] = useState(t("features.valueCopy", { value0: name.slice(0, 75) })),
    [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null),
    [message, setMessage] = useState(""),
    [preferencesFailed, setPreferencesFailed] = useState(false),
    [attempt, setAttempt] = useState(0);
  const lock = useRef(false),
    key = useRef<{ name: string; key: string } | null>(null);
  useTriggeredEffect([id, attempt], [], () => {
    const controller = new AbortController();
    setPreferencesFailed(false);
    void getDashboardPreferences(controller.signal)
      .then(setPreferences)
      .catch(() => {
        if (!controller.signal.aborted) setPreferencesFailed(true);
      });
    return () => controller.abort();
  });
  async function preference(favorite: boolean) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    const identity = sessionIdentityRevision();
    try {
      const current = await getDashboardPreferences();
      const next = await saveDashboardPreferences(
        favorite
          ? {
              ...current,
              favorites: current.favorites.includes(id)
                ? current.favorites.filter((value) => value !== id)
                : [...current.favorites, id],
            }
          : { ...current, defaultDashboardId: id },
      );
      if (identity === sessionIdentityRevision()) {
        setPreferences(next);
        setMessage(favorite ? t("features.favoriteUpdated") : t("features.personalDefaultSaved"));
      }
    } catch (e) {
      if (identity === sessionIdentityRevision())
        setError(e instanceof Error ? e.message : t("features.preferenceFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function copy() {
    if (lock.current || !copyName.trim()) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    const identity = sessionIdentityRevision();
    const name = copyName.trim();
    if (key.current?.name !== name) key.current = { name, key: commandKey() };
    try {
      const copied = await copyDashboard(id, name, key.current.key);
      if (identity === sessionIdentityRevision()) navigate(`/dashboards/${copied.id}/edit`);
    } catch (e) {
      if (identity === sessionIdentityRevision())
        setError(e instanceof Error ? e.message : t("features.copyFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  async function exportTemplate() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    try {
      const template = await exportDashboardTemplate(id);
      const url = URL.createObjectURL(
        new Blob([JSON.stringify(template, null, 2)], { type: "application/json" }),
      );
      const link = document.createElement("a");
      link.href = url;
      link.download = "dashboard-template.json";
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (e) {
      setError(e instanceof Error ? e.message : t("features.exportFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="dashboard-management">
      {permissions?.includes(DashboardPermission.DELETE) ? (
        <DashboardDeletion id={id} name={name} disabled={disabled || busy} onDeleted={onDeleted} />
      ) : null}
      {published && (!permissions || permissions.includes(DashboardPermission.EXPORT)) ? (
        <button
          type="button"
          className="ghost-button"
          disabled={disabled || busy}
          onClick={() => void exportTemplate()}
        >
          {t("features.exportTemplate")}
        </button>
      ) : null}
      {published ? (
        <section className="dashboard-settings-section">
          <h3>{t("features.personalPreferences")}</h3>
          <div className="action-row">
            <button
              className="ghost-button"
              disabled={disabled || busy}
              onClick={() => void preference(false)}
            >
              {t("features.setAsPersonalDefault")}
            </button>
            <button
              className="ghost-button"
              disabled={disabled || busy || !preferences}
              onClick={() => void preference(true)}
            >
              {preferences?.favorites.includes(id)
                ? t("features.removeFromFavorites")
                : t("features.addToFavorites")}
            </button>
          </div>
          {preferencesFailed && !preferences ? (
            <LoadFailure
              message={t("features.preferencesDidNotLoad")}
              onRetry={() => setAttempt((value) => value + 1)}
            />
          ) : null}
        </section>
      ) : null}
      {!permissions || permissions.includes(DashboardPermission.COPY) ? (
        <section className="dashboard-settings-section">
          <h3>{t("features.copy")}</h3>
          <button
            className="ghost-button"
            disabled={disabled || busy}
            onClick={() => setCopyOpen(true)}
          >
            {t("features.copyDashboard")}
          </button>
        </section>
      ) : null}
      {message ? <p role="status">{message}</p> : null}
      {error && !copyOpen ? <p role="alert">{error}</p> : null}
      {copyOpen ? (
        <Dialog title={t("features.copyDashboard")} busy={busy} onClose={() => setCopyOpen(false)}>
          <p>
            {published
              ? t("features.copiesTheLatestPublishedRevisionUnpublishedEditsAreExcluded")
              : t("features.copiesTheSavedPrivateDraft")}
          </p>
          {error ? <p role="alert">{error}</p> : null}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void copy();
            }}
          >
            <label>
              {t("features.copyName")}{" "}
              <input
                required
                maxLength={80}
                value={copyName}
                onChange={(e) => setCopyName(e.target.value)}
              />
            </label>
            <button className="primary-button" disabled={busy || !copyName.trim()}>
              {t("features.createCopy")}
            </button>
          </form>
        </Dialog>
      ) : null}
    </div>
  );
}
