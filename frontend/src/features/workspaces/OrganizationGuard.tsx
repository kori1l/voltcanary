import { useEffect, useState, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router-dom";
import { ORGANIZATION_DENIED, selectedOrganization, selectOrganization } from "../../api/client";
import { organization } from "./organizationApi";

const MEMBERSHIP_RECHECK_MS = 60_000;

export function OrganizationGuard({ children }: { children: ReactNode }) {
  const selected = selectedOrganization();
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [verified, setVerified] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!selected) return;
    let controller: AbortController | undefined;
    function verify() {
      if (!selected || document.hidden) return;
      controller?.abort();
      controller = new AbortController();
      const { signal } = controller;
      void organization(selected, signal)
        .then(() => {
          if (signal.aborted) return;
          setVerified(selected);
          setFailed(false);
        })
        .catch(() => {
          if (signal.aborted) return;
          setVerified(null);
          setFailed(true);
        });
    }
    verify();
    const timer = window.setInterval(verify, MEMBERSHIP_RECHECK_MS);
    window.addEventListener(ORGANIZATION_DENIED, verify);
    window.addEventListener("focus", verify);
    document.addEventListener("visibilitychange", verify);
    return () => {
      controller?.abort();
      window.clearInterval(timer);
      window.removeEventListener(ORGANIZATION_DENIED, verify);
      window.removeEventListener("focus", verify);
      document.removeEventListener("visibilitychange", verify);
    };
  }, [selected]);

  if (!selected || selected === verified) return children;
  if (!failed) return null;
  return (
    <main>
      <p role="alert">{t("organization.unavailable")}</p>
      <button
        type="button"
        onClick={() => {
          navigate("/devices", { replace: true });
          selectOrganization(null);
        }}
      >
        {t("organization.personal")}
      </button>
    </main>
  );
}
