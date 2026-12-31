import { useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { resetPassword } from "../auth/authApi";
import { AuthShell } from "../auth/AuthShell";
import { PasswordField } from "../auth/PasswordField";
import { useIncomingToken } from "../auth/useIncomingToken";
import { tokenErrorMessage } from "../auth/tokenErrorMessage";

export function ResetPasswordPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const { token, setToken, fromLink } = useIncomingToken();
  const [newPassword, setNewPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting) return;
    setError(null);
    setIsSubmitting(true);
    try {
      await resetPassword(token, newPassword);
      navigate("/login", { replace: true });
    } catch (requestError) {
      setError(tokenErrorMessage(requestError, t("pages.resetYourPassword")));
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AuthShell
      title={t("pages.setNewPassword")}
      description={t("pages.reviewThePasswordRequirementsThenApplyYourResetTokenInvalid")}
    >
      <form className="form-stack" onSubmit={onSubmit}>
        <details open={!fromLink}>
          <summary>
            {fromLink
              ? t("pages.resetTokenReceivedFromLinkManualOverride")
              : t("pages.enterResetTokenManually")}
          </summary>
          <label>
            {t("pages.resetToken")}{" "}
            <input
              value={token}
              onChange={(event) => setToken(event.target.value)}
              autoComplete="one-time-code"
              required
            />
          </label>
        </details>
        <PasswordField
          label={t("auth.newPassword")}
          value={newPassword}
          onChange={setNewPassword}
          newPassword
          disabled={isSubmitting}
        />
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        <button className="primary-button" type="submit" disabled={isSubmitting}>
          {isSubmitting ? t("aiAgent.saving") : t("auth.changePassword")}
        </button>
      </form>
      <Link className="auth-link" to="/forgot-password">
        {t("pages.requestANewToken")}
      </Link>
      <Link className="auth-link" to="/login">
        {t("pages.backToSignIn")}
      </Link>
    </AuthShell>
  );
}
