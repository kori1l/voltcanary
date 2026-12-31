import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiError } from "../../api/client";
import { HttpStatus } from "../../api/httpStatus";
import { WorkspaceMemberStatus, WorkspaceRole } from "./workspaceContract";
import type { Member, Workspace } from "./workspacesApi";
import {
  organization,
  OrganizationCapability,
  permissions,
  provisionOrganization,
  replacePermissions,
  type OrganizationBinding,
} from "./organizationApi";

interface Props {
  workspace: Workspace;
  members: Member[];
  onSelectAccount: (account: string) => void;
  refresh: () => void;
}

export function OrganizationSetup({ workspace, members, onSelectAccount, refresh }: Props) {
  const { t } = useTranslation();
  const [binding, setBinding] = useState<OrganizationBinding | null>();
  const [subject, setSubject] = useState("");
  const [values, setValues] = useState<OrganizationCapability[]>();
  const [reviewed, setReviewed] = useState(false);
  const [failed, setFailed] = useState(false);
  const [saving, setSaving] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    void organization(workspace.id, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setBinding(result);
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        if (error instanceof ApiError && error.status === HttpStatus.NOT_FOUND) setBinding(null);
        else setFailed(true);
      });
    return () => controller.abort();
  }, [workspace.id]);
  useEffect(() => {
    if (!subject) return;
    const controller = new AbortController();
    void permissions(workspace.id, subject, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setValues(result);
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true);
      });
    return () => controller.abort();
  }, [subject, workspace.id]);

  async function save() {
    if (!reviewed || saving) return;
    setSaving(true);
    try {
      if (binding === null) await provisionOrganization(workspace.id, workspace.name);
      else if (binding && subject && values)
        await replacePermissions(workspace.id, subject, values);
      refresh();
    } catch {
      setFailed(true);
    } finally {
      setSaving(false);
      setReviewed(false);
    }
  }

  if (binding === undefined)
    return failed ? <p role="alert">{t("organization.unavailable")}</p> : null;
  return (
    <section className="panel">
      <h2>{t("organization.title")}</h2>
      {binding && (
        <button type="button" onClick={() => onSelectAccount(binding.accountId)}>
          {t("organization.useAccount", { name: binding.name })} · {binding.accountId}
        </button>
      )}
      {binding?.membership.role === WorkspaceRole.OWNER && (
        <fieldset disabled={saving}>
          <label>
            {t("organization.configure")}
            <select
              value={subject}
              onChange={(e) => {
                setSubject(e.target.value);
                setValues(undefined);
                setReviewed(false);
                setFailed(false);
              }}
            >
              <option value="">{t("organization.chooseMember")}</option>
              {members
                .filter((m) => m.status === WorkspaceMemberStatus.ACTIVE)
                .map((m) => (
                  <option key={m.userId} value={m.userId}>
                    {m.userId === binding.membership.userId ? t("organization.me") : m.userId}
                  </option>
                ))}
            </select>
          </label>
          {values &&
            Object.values(OrganizationCapability).map((capability) => (
              <label key={capability}>
                <input
                  type="checkbox"
                  checked={values.includes(capability)}
                  onChange={(e) => {
                    setReviewed(false);
                    setValues(
                      e.target.checked
                        ? [...values, capability]
                        : values.filter((v) => v !== capability),
                    );
                  }}
                />
                {t(`organization.capability.${capability}`)}
              </label>
            ))}
        </fieldset>
      )}
      {(binding === null || values) && (
        <>
          <p>{binding ? t("organization.separate") : t("organization.independent")}</p>
          <label>
            <input
              type="checkbox"
              checked={reviewed}
              onChange={(e) => setReviewed(e.target.checked)}
            />
            {t("organization.review", { name: workspace.name })}
          </label>
          <button type="button" disabled={!reviewed || saving} onClick={() => void save()}>
            {binding ? t("organization.save") : t("organization.create")}
          </button>
        </>
      )}
      {failed && <p role="alert">{t("features.workspaceCommandFailed")}</p>}
    </section>
  );
}
