import { codeLabel } from "../../shared/codeLabel";
import { ResourceStatus, useSectionResource } from "../../components/useSectionResource";
import { UserStatus, UserRole } from "../../auth/identityStates";
import { Trans, useTranslation } from "react-i18next";
import { PageNavigation } from "../../components/PageNavigation";
import { useDebouncedValue } from "../../components/useDebouncedValue";
import { useEffect, useState, useCallback } from "react";
import { Link } from "react-router-dom";
import {
  listAdminUsers,
  me,
  updateAdminUserRole,
  updateAdminUserStatus,
  type AdminUserResponse,
  type MeResponse,
} from "../../auth/authApi";
import { SectionFeedback } from "../../components/SectionFeedback";
import { PageHeader } from "../../components/PageHeader";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { AdminSessions } from "./AdminSessions";

const roles = [UserRole.USER, UserRole.SUPPORT, UserRole.ADMIN];
/** Deletion has its own flow, so it is not offered here. */
const statuses: AdminUserResponse["status"][] = [
  UserStatus.ACTIVE,
  UserStatus.DISABLED,
  UserStatus.LOCKED,
  UserStatus.PENDING_VERIFICATION,
];

export function AdminWorkspace() {
  const { t } = useTranslation();
  const profile = useSectionResource<MeResponse>();
  useEffect(() => {
    void profile.load(me);
  }, [profile.load]);
  return (
    <>
      <PageHeader
        title={t("app.admin")}
        description={t("features.userAccessAndRefreshSessionsPersonalSecurityIsAvailableIn")}
        actions={
          <Link className="ghost-button button-link" to="/settings">
            {t("app.personalSettings")}
          </Link>
        }
      />
      <SectionFeedback
        resource={profile}
        label={t("features.administratorProfile")}
        onRetry={() => void profile.load(me)}
      />
      {profile.data?.role === UserRole.ADMIN ? (
        <AdminUsers currentUserId={profile.data.id} onCurrentUserChanged={() => profile.load(me)} />
      ) : profile.data ? (
        <section className="panel">
          <h2>{t("features.administratorAccessRequired")}</h2>
          <p>
            <Trans
              i18nKey="features.yourRoleIsUserAdministrationRequiresAdminAccess"
              values={{ value0: codeLabel(profile.data.role) }}
            />
          </p>
        </section>
      ) : null}
    </>
  );
}

function AdminUsers({
  currentUserId,
  onCurrentUserChanged,
}: {
  currentUserId: string;
  onCurrentUserChanged: () => Promise<unknown>;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const appliedSearch = useDebouncedValue(search.trim());
  const users = useSectionResource<AdminUserResponse[]>(JSON.stringify([page, appliedSearch]));
  const [selected, setSelected] = useState<AdminUserResponse | null>(null);
  const confirmation = useActionConfirmation();
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const { load: loadUsers } = users;
  const load = useCallback(
    () =>
      loadUsers(
        () => listAdminUsers(page, appliedSearch),
        (data) => !data.length,
      ),
    [loadUsers, page, appliedSearch],
  );
  useEffect(() => {
    void load();
  }, [load]);
  async function apply(user: AdminUserResponse, kind: "role" | "status", value: string) {
    if (busy) return;
    const accepted = await confirmation.confirm({
      title: kind === "role" ? t("features.applyRoleChange") : t("features.applyStatusChange"),
      object: user.email,
      impact: t("features.valueWillChangeFromValueToValueValue", {
        value0: kind === "role" ? t("features.role") : t("pages.status"),
        value1: user[kind],
        value2: value,
        value3:
          kind === "status" && value !== UserStatus.ACTIVE
            ? t("features.loginAndRefreshWillBeBlockedExistingAccessTokens")
            : t("features.futureAuthorizedActionsWillUseTheResultingAccessundefined"),
      }),
    });
    if (accepted === null) return;
    setBusy(true);
    setMessage(null);
    setError(null);
    try {
      const updated =
        kind === "role"
          ? await updateAdminUserRole(user.id, value as AdminUserResponse["role"])
          : await updateAdminUserStatus(user.id, value as AdminUserResponse["status"]);
      users.update((current) => current.map((item) => (item.id === updated.id ? updated : item)));
      setMessage(
        t("features.valueValueChangedToValue", {
          value0: user.email,
          value1: kind === "role" ? t("features.role2") : t("features.status"),
          value2: updated[kind],
        }),
      );
      if (updated.id === currentUserId) await onCurrentUserChanged();
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.accessChangeFailed"));
    } finally {
      setBusy(false);
    }
  }
  const visible = users.data ?? [];
  return (
    <>
      {confirmation.dialog}
      <section className="panel">
        <div className="section-header">
          <h2>{t("features.userAccess")}</h2>
          <button
            type="button"
            className="ghost-button"
            onClick={() => void load()}
            disabled={busy || users.refreshing}
          >
            {t("features.refreshUsers")}
          </button>
        </div>
        <label className="console-field">
          {t("features.searchUsers")}{" "}
          <input
            type="search"
            value={search}
            onChange={(event) => {
              setSearch(event.target.value);
              setPage(0);
            }}
          />
        </label>
        <SectionFeedback
          resource={users}
          label={t("features.users")}
          onRetry={() => void load()}
          emptyMessage={t("features.noUserRecordsWereReturned")}
        />
        {message ? (
          <div className="success-message" role="status">
            {message}
          </div>
        ) : null}
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        <PageNavigation
          offset={page * 100}
          size={100}
          loaded={visible.length}
          hasMore={visible.length === 100}
          loading={busy || users.status === ResourceStatus.LOADING || users.refreshing}
          onChange={(offset) => setPage(offset / 100)}
        />
        <div className="admin-user-list">
          {visible.map((user) => (
            <AdminUserRow
              key={user.id}
              user={user}
              busy={busy}
              onApply={apply}
              onSessions={() => setSelected(user)}
            />
          ))}
        </div>
        {users.data?.length && !visible.length ? (
          <p>
            {t("features.noUsersMatchThisSearch")}{" "}
            <button type="button" className="ghost-button" onClick={() => setSearch("")}>
              {t("features.clearSearch")}
            </button>
          </p>
        ) : null}
      </section>
      {selected ? (
        <AdminSessions key={selected.id} user={selected} onClose={() => setSelected(null)} />
      ) : null}
    </>
  );
}

function AdminUserRow({
  user,
  busy,
  onApply,
  onSessions,
}: {
  user: AdminUserResponse;
  busy: boolean;
  onApply: (user: AdminUserResponse, kind: "role" | "status", value: string) => Promise<void>;
  onSessions: () => void;
}) {
  const { t } = useTranslation();
  const [role, setRole] = useState(user.role);
  const [status, setStatus] = useState(user.status);
  useEffect(() => {
    setRole(user.role);
  }, [user.role]);
  useEffect(() => {
    setStatus(user.status);
  }, [user.status]);
  return (
    <article className="admin-access-row">
      <div>
        <strong>{user.email}</strong>
        <p>
          <Trans
            i18nKey="features.saved2"
            values={{
              value0: user.emailVerified
                ? t("features.emailVerified")
                : t("features.emailNotVerified"),
              value1: codeLabel(user.role),
              value2: codeLabel(user.status),
            }}
          />
        </p>
        <details>
          <summary>{t("features.identityDetails")}</summary>
          <code>{user.id}</code>
        </details>
      </div>
      <div className="console-field">
        <label>
          {t("features.roleFor")} {user.email}
          <select
            value={role}
            onChange={(event) => setRole(event.target.value as AdminUserResponse["role"])}
            disabled={busy}
          >
            {roles.map((value) => (
              <option key={value} value={value}>
                {codeLabel(value)}
              </option>
            ))}
          </select>
        </label>
        <button
          type="button"
          className="ghost-button"
          disabled={busy || role === user.role}
          onClick={() => void onApply(user, "role", role)}
        >
          {t("features.applyRole")}
        </button>
      </div>
      <div className="console-field">
        <label>
          {t("features.statusFor")} {user.email}
          <select
            value={status}
            onChange={(event) => setStatus(event.target.value as AdminUserResponse["status"])}
            disabled={busy}
          >
            {!statuses.includes(user.status) ? (
              <option value={user.status}>{codeLabel(user.status)}</option>
            ) : null}
            {statuses.map((value) => (
              <option key={value} value={value}>
                {codeLabel(value)}
              </option>
            ))}
          </select>
        </label>
        <button
          type="button"
          className="ghost-button"
          disabled={busy || status === user.status || user.status === UserStatus.DELETED}
          onClick={() => void onApply(user, "status", status)}
        >
          {t("features.applyStatus")}
        </button>
      </div>
      <button className="ghost-button" type="button" onClick={onSessions} disabled={busy}>
        {t("features.viewSessions")}
      </button>
    </article>
  );
}
