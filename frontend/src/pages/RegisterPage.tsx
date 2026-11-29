import { useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { login, register } from "../auth/authApi";
import { setSession } from "../api/client";
import { AuthShell } from "../auth/AuthShell";
import { PasswordField } from "../auth/PasswordField";

export function RegisterPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [registered, setRegistered] = useState(false);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting) return;
    setError(null);
    setIsSubmitting(true);
    try {
      if (!registered) {
        await register({ email, password });
        setRegistered(true);
      }
      const tokens = await login({ email, password });
      setSession(tokens.accessToken, tokens.sessionId);
      navigate("/devices", { replace: true });
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("pages.registrationFailed"),
      );
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AuthShell
      title={t("pages.createAnAccount")}
      description={t("pages.registerToConnectAndMonitorYourDevices")}
    >
      <form className="form-stack" onSubmit={onSubmit}>
        <label>
          {t("pages.email")}{" "}
          <input
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            type="email"
            autoComplete="email"
            required
            disabled={isSubmitting || registered}
          />
        </label>
        <PasswordField
          label={t("pages.password")}
          value={password}
          onChange={setPassword}
          newPassword
          disabled={isSubmitting}
        />
        {registered && error ? (
          <p role="status">{t("pages.accountCreatedRetrySignInOrUseTheSignIn")}</p>
        ) : null}
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        <button className="primary-button" type="submit" disabled={isSubmitting}>
          {isSubmitting
            ? t("pages.working")
            : registered
              ? t("pages.retrySignIn")
              : t("pages.register")}
        </button>
      </form>
      <Link className="auth-link" to="/login">
        {t("pages.signIn")}
      </Link>
      <Link className="auth-link auth-link-secondary" to="/verify-email">
        {t("pages.verifyEmail")}
      </Link>
    </AuthShell>
  );
}
