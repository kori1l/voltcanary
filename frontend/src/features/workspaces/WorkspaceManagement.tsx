import {
  ResourceAction,
  ResourceSubjectKind,
  ResourceScopeKind,
  resourceActionSchema,
  resourceSubjectKindSchema,
  resourceScopeKindSchema,
} from "../../shared/resourceAuthorization";
import {
  WorkspaceRole,
  WorkspaceMemberStatus,
  assignableWorkspaceRoleSchema,
  type AssignableWorkspaceRole,
  workspacePolicy,
} from "./workspaceContract";
import { Trans, useTranslation } from "react-i18next";
import { t as translate } from "../../i18n";
import { useRef, useState } from "react";
import { Link } from "react-router-dom";
import { PageHeader } from "../../components/PageHeader";
import * as api from "./workspacesApi";
import { selectedOrganization } from "../../api/client";
import { OrganizationSetup } from "./OrganizationSetup";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
const actions = Object.values(ResourceAction);
export function WorkspaceManagement() {
  const { t } = useTranslation();
  const active = selectedOrganization();
  const [workspaces, setWorkspaces] = useState<api.Workspace[]>([]),
    [selected, setSelected] = useState(active ?? "");
  const [members, setMembers] = useState<api.Member[]>([]),
    [teams, setTeams] = useState<api.Team[]>([]),
    [grants, setGrants] = useState<api.ResourceGrant[]>([]),
    [audit, setAudit] = useState<Record<string, unknown>[]>([]);
  const [name, setName] = useState(""),
    [user, setUser] = useState(""),
    [role, setRole] = useState<AssignableWorkspaceRole>(WorkspaceRole.MEMBER),
    [teamName, setTeamName] = useState(""),
    [teamUsers, setTeamUsers] = useState<string[]>([]);
  const [account, setAccount] = useState(""),
    [subject, setSubject] = useState(""),
    [subjectKind, setSubjectKind] = useState<ResourceSubjectKind>(ResourceSubjectKind.USER),
    [scopeKind, setScopeKind] = useState<ResourceScopeKind>(ResourceScopeKind.DEVICE),
    [resource, setResource] = useState(""),
    [action, setAction] = useState<ResourceAction>(ResourceAction.DEVICE_READ);
  const [reviewed, setReviewed] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null),
    [message, setMessage] = useState(""),
    [reload, setReload] = useState(0);
  const lock = useRef(false);
  useTriggeredEffect([reload], [active], () => {
    const c = new AbortController();
    void api
      .listWorkspaces(c.signal)
      .then((items) => {
        if (!c.signal.aborted)
          setWorkspaces(active ? items.filter((item) => item.id === active) : items);
      })
      .catch((e) => {
        if (!c.signal.aborted)
          setError(e instanceof Error ? e.message : translate("features.workspaceListUnavailable"));
      });
    return () => c.abort();
  });
  useTriggeredEffect([reload], [selected], () => {
    const c = new AbortController();
    setMembers([]);
    setAccount("");
    setResource("");
    setSubject("");
    setTeamUsers([]);
    setUser("");
    setTeamName("");
    setTeams([]);
    setGrants([]);
    setAudit([]);
    setReviewed(false);
    if (selected)
      void Promise.all([
        api.listMembers(selected, c.signal),
        api.listTeams(selected, c.signal),
        api.workspaceAudit(selected, c.signal),
      ])
        .then(([m, t, a]) => {
          if (!c.signal.aborted) {
            setMembers(m);
            setTeams(t);
            setAudit(a);
          }
        })
        .catch((e) => {
          if (!c.signal.aborted)
            setError(e instanceof Error ? e.message : translate("features.membershipUnavailable"));
        });
    return () => c.abort();
  });
  useTriggeredEffect([reload], [selected, account], () => {
    const c = new AbortController();
    setGrants([]);
    if (selected && account)
      void api
        .listResourceGrants(selected, account, c.signal)
        .then((items) => {
          if (!c.signal.aborted) setGrants(items);
        })
        .catch((e) => {
          if (!c.signal.aborted)
            setError(
              e instanceof Error ? e.message : translate("features.resourceGrantsUnavailable"),
            );
        });
    return () => c.abort();
  });
  async function command(task: () => Promise<unknown>) {
    if (lock.current || !reviewed) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    setMessage("");
    try {
      await task();
      setMessage(t("features.reviewedChangeSaved"));
      setReload((n) => n + 1);
      setReviewed(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : t("features.workspaceCommandFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <>
      <PageHeader title={t("features.workspaces")} />
      <Link to="/dashboards">{t("app.dashboards")}</Link>
      <p>
        {t(
          "features.membershipPreservesPersonalOwnershipResourceCapabilitiesAreIndependentFromDashboard",
        )}
      </p>
      <fieldset disabled={busy}>
        <label>
          {t("features.workspace")}{" "}
          <select
            disabled={Boolean(active)}
            value={selected}
            onChange={(e) => setSelected(e.target.value)}
          >
            <option value="">{t("features.selectWorkspace")}</option>
            {workspaces.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name}
              </option>
            ))}
          </select>
        </label>
        {!active && (
          <label>
            {t("features.newWorkspaceName")}{" "}
            <input
              maxLength={workspacePolicy.maxNameCharacters}
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        )}
        <label>
          <input
            type="checkbox"
            checked={reviewed}
            onChange={(e) => setReviewed(e.target.checked)}
          />{" "}
          {t("features.iReviewedTheSelectedChangeIdentitiesAndCapabilities")}
        </label>
        {!active && (
          <button
            type="button"
            disabled={!reviewed || !name.trim()}
            onClick={() => void command(() => api.createWorkspace(name))}
          >
            {t("features.createWorkspace")}
          </button>
        )}
        {selected ? (
          <>
            {workspaces
              .filter((row) => row.id === selected)
              .map((workspace) => (
                <OrganizationSetup
                  key={workspace.id + reload}
                  workspace={workspace}
                  members={members}
                  onSelectAccount={(id) => {
                    setAccount(id);
                    setReviewed(false);
                  }}
                  refresh={() => setReload((current) => current + 1)}
                />
              ))}
            <section className="panel">
              <h2>{t("features.members")}</h2>
              <ul>
                {members.map((m) => (
                  <li key={m.userId}>
                    {m.userId} · {t(`workspace.role.${m.role}`)} ·{" "}
                    {t(`workspace.memberStatus.${m.status}`)}
                    {m.role !== WorkspaceRole.OWNER && m.status === WorkspaceMemberStatus.ACTIVE ? (
                      <button
                        type="button"
                        disabled={!reviewed}
                        onClick={() => void command(() => api.removeMember(selected, m.userId))}
                      >
                        {t("features.removeMember")}
                      </button>
                    ) : null}
                  </li>
                ))}
              </ul>
              <label>
                {t("features.existingUserId")}{" "}
                <input value={user} onChange={(e) => setUser(e.target.value)} />
              </label>
              <label>
                {t("features.role")}{" "}
                <select
                  value={role}
                  onChange={(e) => setRole(assignableWorkspaceRoleSchema.parse(e.target.value))}
                >
                  <option value={WorkspaceRole.MEMBER}>{t("workspace.role.MEMBER")}</option>
                  <option value={WorkspaceRole.MANAGER}>{t("workspace.role.MANAGER")}</option>
                </select>
              </label>
              <button
                type="button"
                disabled={!reviewed || !user}
                onClick={() => void command(() => api.saveMember(selected, user, role))}
              >
                {t("features.saveReviewedMembership")}
              </button>
              <button
                type="button"
                disabled={
                  !reviewed ||
                  !members.some(
                    (m) => m.userId === user && m.status === WorkspaceMemberStatus.ACTIVE,
                  )
                }
                onClick={() => void command(() => api.transferWorkspace(selected, user))}
              >
                {t("features.transferOwnershipAndRemoveFormerOwner")}
              </button>
            </section>
            <section className="panel">
              <h2>{t("features.teams")}</h2>
              {teams.map((team) => (
                <p key={team.id}>
                  <Trans
                    i18nKey="features.activeAssignments2"
                    values={{ value0: team.name, value1: team.userIds.length }}
                  />
                </p>
              ))}
              <label>
                {t("features.teamName")}{" "}
                <input
                  maxLength={workspacePolicy.maxNameCharacters}
                  value={teamName}
                  onChange={(e) => setTeamName(e.target.value)}
                />
              </label>
              {members
                .filter((m) => m.status === WorkspaceMemberStatus.ACTIVE)
                .map((m) => (
                  <label key={m.userId}>
                    <input
                      type="checkbox"
                      checked={teamUsers.includes(m.userId)}
                      onChange={(e) =>
                        setTeamUsers((prior) =>
                          e.target.checked
                            ? [...prior, m.userId]
                            : prior.filter((id) => id !== m.userId),
                        )
                      }
                    />
                    {m.userId}
                  </label>
                ))}
              <button
                type="button"
                disabled={!reviewed || !teamName.trim()}
                onClick={() => void command(() => api.createTeam(selected, teamName, teamUsers))}
              >
                {t("features.createReviewedTeam")}
              </button>
            </section>
            <section className="panel">
              <h2>{t("features.resources")}</h2>
              <label>
                {t("features.personalAccountId")}{" "}
                <input value={account} onChange={(e) => setAccount(e.target.value)} />
              </label>
              <p>{t("features.associationRequiresConsentFromTheSignedInPersonalOwner")}</p>
              <button
                type="button"
                disabled={!reviewed || !account}
                onClick={() => void command(() => api.associateAccount(selected, account, true))}
              >
                {t("features.associateMyAccount")}
              </button>
              <button
                type="button"
                disabled={!reviewed || !account}
                onClick={() => void command(() => api.associateAccount(selected, account, false))}
              >
                {t("features.detachMyAccount")}
              </button>
              <label>
                {t("features.recipientKind")}{" "}
                <select
                  value={subjectKind}
                  onChange={(e) => setSubjectKind(resourceSubjectKindSchema.parse(e.target.value))}
                >
                  <option value={ResourceSubjectKind.USER}>
                    {t("workspace.resourceSubject.USER")}
                  </option>
                  <option value={ResourceSubjectKind.TEAM}>
                    {t("workspace.resourceSubject.TEAM")}
                  </option>
                </select>
              </label>
              <label>
                {t("features.recipient")}{" "}
                <select value={subject} onChange={(e) => setSubject(e.target.value)}>
                  <option value="">{t("features.chooseRecipient")}</option>
                  {(subjectKind === ResourceSubjectKind.USER
                    ? members
                        .filter((m) => m.status === WorkspaceMemberStatus.ACTIVE)
                        .map((m) => ({ id: m.userId, name: m.userId }))
                    : teams
                  ).map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                {t("features.capability")}{" "}
                <select
                  value={action}
                  onChange={(e) => setAction(resourceActionSchema.parse(e.target.value))}
                >
                  {actions.map((a) => (
                    <option key={a} value={a}>
                      {t(`workspace.resourceAction.${a}`)}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                {t("features.scope")}{" "}
                <select
                  value={scopeKind}
                  onChange={(e) => setScopeKind(resourceScopeKindSchema.parse(e.target.value))}
                >
                  <option value={ResourceScopeKind.DEVICE}>
                    {t("workspace.resourceScope.DEVICE")}
                  </option>
                  <option value={ResourceScopeKind.LOCATION}>
                    {t("workspace.resourceScope.LOCATION")}
                  </option>
                </select>
              </label>
              <label>
                {t("features.ownedResourceId")}{" "}
                <input value={resource} onChange={(e) => setResource(e.target.value)} />
              </label>
              <button
                type="button"
                disabled={!reviewed || !account || !subject || !resource}
                onClick={() =>
                  void command(() =>
                    api.saveResourceGrant(selected, {
                      accountId: account,
                      subjectId: subject,
                      subjectKind,
                      action,
                      scopeKind,
                      resourceId: resource,
                    }),
                  )
                }
              >
                {t("features.saveExplicitResourceGrant")}
              </button>
              <ul>
                {grants.map((g) => (
                  <li key={g.id}>
                    {t(`workspace.resourceSubject.${g.subjectKind}`)} {g.subjectId} ·{" "}
                    {t(`workspace.resourceAction.${g.action}`)} ·{" "}
                    {t(`workspace.resourceScope.${g.scopeKind}`)} {g.resourceId}
                    <button
                      type="button"
                      disabled={!reviewed}
                      onClick={() =>
                        void command(() => api.revokeResourceGrant(selected, account, g.id))
                      }
                    >
                      {t("devices.revoke")}
                    </button>
                  </li>
                ))}
              </ul>
            </section>
            <section className="panel">
              <h2>{t("features.membershipAudit")}</h2>
              {audit.map((entry, i) => (
                <p key={i}>
                  {String(entry.action)} · {String(entry.actor_id)} · {String(entry.occurred_at)}
                </p>
              ))}
            </section>
          </>
        ) : null}
      </fieldset>
      {error ? (
        <p role="alert">
          {error}
          <button type="button" onClick={() => setReload((n) => n + 1)}>
            {t("features.reloadCurrentAccess")}
          </button>
        </p>
      ) : null}
      {message ? <p role="status">{message}</p> : null}
    </>
  );
}
