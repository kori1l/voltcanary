import { useTranslation } from "react-i18next";
import { useEffect, useState, useCallback } from "react";
import {
  listAdminUserSessions,
  revokeAdminUserSessions,
  type AdminRefreshSessionResponse,
  type AdminUserResponse,
} from "../../auth/authApi";
import { Dialog } from "../../components/Dialog";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { useSectionResource } from "../../components/useSectionResource";
import { SectionFeedback } from "../../components/SectionFeedback";
import { TimeDisplay } from "../../components/TimeDisplay";

export function AdminSessions({ user, onClose }: { user: AdminUserResponse; onClose: () => void }) {
  const { t } = useTranslation();
  const sessions = useSectionResource<AdminRefreshSessionResponse[]>(user.id);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const confirmation = useActionConfirmation();
  const { load: loadSessions } = sessions;
  const load = useCallback(
    () =>
      loadSessions(
        () => listAdminUserSessions(user.id),
        (data) => !data.length,
      ),
    [loadSessions, user.id],
  );
  useEffect(() => {
    void load();
  }, [load]);
  async function revoke() {
    const accepted = await confirmation.confirm({
      title: t("features.revokeRefreshSessions"),
      object: user.email,
      impact: t("features.allActiveRefreshSessionsForThisUserWillBe"),
    });
    if (accepted === null) return;
    setBusy(true);
    setError(null);
    try {
      const response = await revokeAdminUserSessions(user.id);
      setMessage(t("features.valueRefreshSessionsRevoked", { value0: response.revokedCount }));
      await load();
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.couldNotRevokeSessions"));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <Dialog
        title={t("features.sessionsValue", { value0: user.email })}
        onClose={onClose}
        busy={busy}
        wide
        footer={
          <button
            className="danger-button"
            type="button"
            disabled={busy || !sessions.data?.some((session) => session.active)}
            onClick={() => void revoke()}
          >
            {t("features.revokeAllRefreshSessions")}
          </button>
        }
      >
        <SectionFeedback
          resource={sessions}
          label={t("features.refreshSessions")}
          onRetry={() => void load()}
          emptyMessage={t("features.noRefreshSessionsForThisUser")}
        />
        {message ? (
          <p className="success-message" role="status">
            {message}
          </p>
        ) : null}
        {error ? (
          <p className="error-message" role="alert">
            {error}
          </p>
        ) : null}
        {sessions.data?.map((session) => (
          <article className="panel" key={session.id}>
            <strong>
              {session.active
                ? t("features.activeRefreshSession")
                : session.revokedAt
                  ? t("features.revokedRefreshSession")
                  : t("features.expiredRefreshSession")}
            </strong>
            <dl className="detail-list">
              <div>
                <dt>{t("devices.created")}</dt>
                <dd>
                  <TimeDisplay value={session.createdAt} />
                </dd>
              </div>
              <div>
                <dt>{t("features.expires")}</dt>
                <dd>
                  <TimeDisplay value={session.expiresAt} />
                </dd>
              </div>
              {session.revokedAt ? (
                <div>
                  <dt>{t("features.revoked")}</dt>
                  <dd>
                    <TimeDisplay value={session.revokedAt} />
                  </dd>
                </div>
              ) : null}
            </dl>
            <details>
              <summary>{t("features.sessionIdentifier")}</summary>
              <code>{session.id}</code>
            </details>
          </article>
        ))}
      </Dialog>
      {confirmation.dialog}
    </>
  );
}
