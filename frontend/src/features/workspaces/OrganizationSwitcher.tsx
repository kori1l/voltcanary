import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router-dom";
import { selectedOrganization, selectOrganization } from "../../api/client";
import { listWorkspaces, type Workspace } from "./workspacesApi";
import { organization } from "./organizationApi";

export function OrganizationSwitcher({ actor }: { actor: string }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [items, setItems] = useState<Workspace[]>([]);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const selected = selectedOrganization();
  useEffect(() => {
    const controller = new AbortController();
    void listWorkspaces(controller.signal)
      .then((rows) => {
        if (!controller.signal.aborted) setItems(rows);
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true);
      });
    return () => controller.abort();
  }, []);
  async function change(id: string) {
    setBusy(true);
    setFailed(false);
    try {
      if (id) {
        const next = await organization(id);
        if (next.membership.userId !== actor) throw new RangeError();
      }
      navigate("/devices", { replace: true });
      selectOrganization(id || null);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="organization-switcher">
      <label>
        {t("organization.context")}
        <select
          disabled={busy}
          value={selected ?? ""}
          onChange={(e) => void change(e.target.value)}
        >
          <option value="">{t("organization.personal")}</option>
          {selected && !items.some((item) => item.id === selected) && (
            <option value={selected}>{t("organization.unavailable")}</option>
          )}
          {items.map((item) => (
            <option value={item.id} key={item.id}>
              {item.name}
            </option>
          ))}
        </select>
      </label>
      {failed && <span role="alert">{t("organization.switchFailed")}</span>}
      <Link to="/workspaces">{t("features.workspaces")}</Link>
    </div>
  );
}
