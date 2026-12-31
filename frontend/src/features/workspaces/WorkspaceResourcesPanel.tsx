import { useState } from "react";
import { useTranslation } from "react-i18next";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import {
  ResourceAction,
  resourceActionSchema,
  ResourceScopeKind,
  resourceScopeKindSchema,
  ResourceSubjectKind,
  resourceSubjectKindSchema,
} from "../../shared/resourceAuthorization";
import { WorkspaceMemberStatus } from "./workspaceContract";
import type { WorkspacePanelProps } from "./WorkspaceMembersPanel";
import * as api from "./workspacesApi";

const actions = Object.values(ResourceAction);

/** Association of a personal account and explicit grants for its devices and locations. */
export function WorkspaceResourcesPanel({
  workspaceId,
  revision,
  reviewed,
  command,
  members,
  teams,
  grants,
  account,
  onAccount,
}: WorkspacePanelProps & {
  members: api.Member[];
  teams: api.Team[];
  grants: api.ResourceGrant[];
  account: string;
  onAccount: (accountId: string) => void;
}) {
  const { t } = useTranslation();
  const [subject, setSubject] = useState("");
  const [subjectKind, setSubjectKind] = useState<ResourceSubjectKind>(ResourceSubjectKind.USER);
  const [scopeKind, setScopeKind] = useState<ResourceScopeKind>(ResourceScopeKind.DEVICE);
  const [resource, setResource] = useState("");
  const [action, setAction] = useState<ResourceAction>(ResourceAction.DEVICE_READ);
  useTriggeredEffect([workspaceId, revision], [], () => {
    setSubject("");
    setResource("");
  });
  return (
    <section className="panel">
      <h2>{t("features.resources")}</h2>
      <label>
        {t("features.personalAccountId")}{" "}
        <input value={account} onChange={(e) => onAccount(e.target.value)} />
      </label>
      <p>{t("features.associationRequiresConsentFromTheSignedInPersonalOwner")}</p>
      <button
        type="button"
        disabled={!reviewed || !account}
        onClick={() => void command(() => api.associateAccount(workspaceId, account, true))}
      >
        {t("features.associateMyAccount")}
      </button>
      <button
        type="button"
        disabled={!reviewed || !account}
        onClick={() => void command(() => api.associateAccount(workspaceId, account, false))}
      >
        {t("features.detachMyAccount")}
      </button>
      <label>
        {t("features.recipientKind")}{" "}
        <select
          value={subjectKind}
          onChange={(e) => setSubjectKind(resourceSubjectKindSchema.parse(e.target.value))}
        >
          <option value={ResourceSubjectKind.USER}>{t("workspace.resourceSubject.USER")}</option>
          <option value={ResourceSubjectKind.TEAM}>{t("workspace.resourceSubject.TEAM")}</option>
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
          <option value={ResourceScopeKind.DEVICE}>{t("workspace.resourceScope.DEVICE")}</option>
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
            api.saveResourceGrant(workspaceId, {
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
                void command(() => api.revokeResourceGrant(workspaceId, account, g.id))
              }
            >
              {t("devices.revoke")}
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
