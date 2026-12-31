import { WorkspaceMembersPanel } from "./WorkspaceMembersPanel";
import { WorkspaceResourcesPanel } from "./WorkspaceResourcesPanel";
import { WorkspaceTeamsPanel } from "./WorkspaceTeamsPanel";
import { workspacePolicy } from "./workspaceContract";
import { useTranslation } from "react-i18next";
import { t as translate } from "../../i18n";
import { useRef, useState } from "react";
import { Link } from "react-router-dom";
import { PageHeader } from "../../components/PageHeader";
import * as api from "./workspacesApi";
import { selectedOrganization } from "../../api/client";
import { OrganizationSetup } from "./OrganizationSetup";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
export function WorkspaceManagement() {
  const { t } = useTranslation();
  const active = selectedOrganization();
  const [workspaces, setWorkspaces] = useState<api.Workspace[]>([]),
    [selected, setSelected] = useState(active ?? "");
  const [members, setMembers] = useState<api.Member[]>([]),
    [teams, setTeams] = useState<api.Team[]>([]),
    [grants, setGrants] = useState<api.ResourceGrant[]>([]),
    [audit, setAudit] = useState<Record<string, unknown>[]>([]);
  const [name, setName] = useState("");
  const [account, setAccount] = useState("");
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
  const panel = { workspaceId: selected, revision: reload, reviewed, command };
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
            <WorkspaceMembersPanel {...panel} members={members} />
            <WorkspaceTeamsPanel {...panel} members={members} teams={teams} />
            <WorkspaceResourcesPanel
              {...panel}
              members={members}
              teams={teams}
              grants={grants}
              account={account}
              onAccount={setAccount}
            />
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
