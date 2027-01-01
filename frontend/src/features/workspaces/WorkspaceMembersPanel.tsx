import { useState } from "react";
import { useTranslation } from "react-i18next";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import {
  assignableWorkspaceRoleSchema,
  WorkspaceMemberStatus,
  WorkspaceRole,
  type AssignableWorkspaceRole,
} from "./workspaceContract";
import * as api from "./workspacesApi";

/** Runs a change only after the person confirmed that it was reviewed. */
export type ReviewedCommand = (task: () => Promise<unknown>) => Promise<void>;

export interface WorkspacePanelProps {
  workspaceId: string;
  /** Changes after each saved command, so that entered identities are cleared. */
  revision: number;
  reviewed: boolean;
  command: ReviewedCommand;
}

/** Members of a workspace, their roles, and transfer of ownership. */
export function WorkspaceMembersPanel({
  workspaceId,
  revision,
  reviewed,
  command,
  members,
}: WorkspacePanelProps & { members: api.Member[] }) {
  const { t } = useTranslation();
  const [user, setUser] = useState("");
  const [role, setRole] = useState<AssignableWorkspaceRole>(WorkspaceRole.MEMBER);
  useTriggeredEffect([workspaceId, revision], [], () => setUser(""));
  return (
    <section className="panel">
      <h2>{t("features.members")}</h2>
      <ul>
        {members.map((m) => (
          <li key={m.userId}>
            {m.userId} · {t(`workspace.role.${m.role}`)} · {t(`workspace.memberStatus.${m.status}`)}
            {m.role !== WorkspaceRole.OWNER && m.status === WorkspaceMemberStatus.ACTIVE ? (
              <button
                type="button"
                disabled={!reviewed}
                onClick={() => void command(() => api.removeMember(workspaceId, m.userId))}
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
        onClick={() => void command(() => api.saveMember(workspaceId, user, role))}
      >
        {t("features.saveReviewedMembership")}
      </button>
      <button
        type="button"
        disabled={
          !reviewed ||
          !members.some((m) => m.userId === user && m.status === WorkspaceMemberStatus.ACTIVE)
        }
        onClick={() => void command(() => api.transferWorkspace(workspaceId, user))}
      >
        {t("features.transferOwnershipAndRemoveFormerOwner")}
      </button>
    </section>
  );
}
