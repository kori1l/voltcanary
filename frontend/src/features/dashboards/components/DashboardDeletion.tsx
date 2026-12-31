import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { Trans, useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Dialog } from "../../../components/Dialog";
import { deleteDashboard, getDashboard } from "../../../dashboards/dashboardsApi";
import { sessionIdentityRevision } from "../../../api/client";
import { forgetDashboardLayout } from "../model/dashboardLayoutCache";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

export function DashboardDeletion({
  id,
  name,
  disabled = false,
  onDeleted,
}: {
  id: string;
  name: string;
  disabled?: boolean;
  onDeleted?: () => void;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false),
    [etag, setEtag] = useState<string | null>(null);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null);
  const lock = useRef(false),
    generation = useRef(0);
  useTriggeredEffect([id], [], () => () => {
    generation.current++;
  });

  async function prepare() {
    if (lock.current || disabled) return;
    lock.current = true;
    setOpen(true);
    setBusy(true);
    setError(null);
    setEtag(null);
    const identity = sessionIdentityRevision(),
      request = ++generation.current;
    try {
      const view = await getDashboard(id);
      if (request !== generation.current || identity !== sessionIdentityRevision()) return;
      if (!view.permissions.includes(DashboardPermission.DELETE))
        throw new Error(t("features.onlyTheDashboardOwnerCanDeleteIt"));
      setEtag(view.draftEtag);
    } catch (error) {
      if (request === generation.current && identity === sessionIdentityRevision())
        setError(error instanceof Error ? error.message : t("features.unableToPrepareDeletion"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function remove() {
    if (lock.current || !etag || disabled) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    const identity = sessionIdentityRevision(),
      request = generation.current;
    try {
      await deleteDashboard(id, etag);
      if (request !== generation.current || identity !== sessionIdentityRevision()) return;
      forgetDashboardLayout(id);
      setOpen(false);
      onDeleted?.();
      navigate("/dashboards");
    } catch (error) {
      if (request === generation.current && identity === sessionIdentityRevision()) {
        setError(error instanceof Error ? error.message : t("features.unableToDeleteDashboard"));
        setEtag(null);
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  return (
    <section className="dashboard-settings-section">
      <h3>{t("features.deletion")}</h3>
      <button
        type="button"
        className="danger-button"
        disabled={disabled || busy}
        onClick={() => void prepare()}
      >
        {t("features.deleteDashboard")}
      </button>
      {open ? (
        <Dialog
          title={t("features.deleteDashboard2")}
          busy={busy}
          onClose={() => {
            generation.current++;
            setOpen(false);
            setEtag(null);
          }}
        >
          <p>
            <Trans
              i18nKey="features.dashboardWillDisappearFromTheListAndBecomeUnavailable"
              values={{ value0: name }}
            />
          </p>
          {error ? <p role="alert">{error}</p> : null}
          {busy && !etag ? <p role="status">{t("features.preparingDeletion")}</p> : null}
          <div className="action-row">
            <button
              type="button"
              className="danger-button"
              disabled={disabled || busy || !etag}
              onClick={() => void remove()}
            >
              {t("features.confirmDeletion")}
            </button>
            {error ? (
              <button
                type="button"
                className="ghost-button"
                disabled={busy || disabled}
                onClick={() => void prepare()}
              >
                {t("features.refreshBeforeRetry")}
              </button>
            ) : null}
            <button
              type="button"
              className="ghost-button"
              disabled={busy}
              onClick={() => {
                generation.current++;
                setOpen(false);
                setEtag(null);
              }}
            >
              {t("devices.cancel")}
            </button>
          </div>
        </Dialog>
      ) : null}
    </section>
  );
}
