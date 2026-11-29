import { useTranslation } from "react-i18next";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { clearTokens } from "../api/client";
import { logoutAll } from "./authApi";
import { useActionConfirmation } from "../components/useActionConfirmation";

export function PersonalSessionControls() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const confirmation = useActionConfirmation();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  async function signOut() {
    const accepted = await confirmation.confirm({
      title: t("auth.signOutAllRefreshSessions"),
      object: t("auth.yourAccount"),
      impact: t("auth.allOfYourRefreshSessionsWillBeRevokedAnd"),
    });
    if (accepted === null) return;
    setBusy(true);
    setError(null);
    try {
      await logoutAll();
      clearTokens();
      navigate("/login", { replace: true });
    } catch (error) {
      setError(error instanceof Error ? error.message : t("auth.couldNotSignOutSessions"));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="personal-sessions">
      {confirmation.dialog}
      <h3>{t("auth.sessions")}</h3>
      <p>{t("auth.revokeAllRefreshSessionsBelongingToYourAccount")}</p>
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      <button type="button" className="ghost-button" onClick={() => void signOut()} disabled={busy}>
        {busy ? t("auth.signingOut") : t("auth.signOutAllSessions")}
      </button>
    </div>
  );
}
