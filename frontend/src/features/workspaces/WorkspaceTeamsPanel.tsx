import { useState } from "react";
import { Trans, useTranslation } from "react-i18next";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { WorkspaceMemberStatus, workspacePolicy } from "./workspaceContract";
import type { WorkspacePanelProps } from "./WorkspaceMembersPanel";
import * as api from "./workspacesApi";

/** Teams of a workspace and the form for a new one. */
export function WorkspaceTeamsPanel({
  workspaceId,
  revision,
  reviewed,
  command,
  members,
  teams,
}: WorkspacePanelProps & { members: api.Member[]; teams: api.Team[] }) {
  const { t } = useTranslation();
  const [teamName, setTeamName] = useState("");
  const [teamUsers, setTeamUsers] = useState<string[]>([]);
  useTriggeredEffect([workspaceId, revision], [], () => {
    setTeamName("");
    setTeamUsers([]);
  });
  return (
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
                  e.target.checked ? [...prior, m.userId] : prior.filter((id) => id !== m.userId),
                )
              }
            />
            {m.userId}
          </label>
        ))}
      <button
        type="button"
        disabled={!reviewed || !teamName.trim()}
        onClick={() => void command(() => api.createTeam(workspaceId, teamName, teamUsers))}
      >
        {t("features.createReviewedTeam")}
      </button>
    </section>
  );
}
