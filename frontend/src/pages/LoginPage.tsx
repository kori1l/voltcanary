import { useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { safeReturnTo } from "../app/consoleRouteContext";
import { setSession } from "../api/client";
import { login } from "../auth/authApi";
import { AuthShell } from "../auth/AuthShell";
import { PasswordField } from "../auth/PasswordField";

export function LoginPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting) return;
    setError(null);
    setIsSubmitting(true);
    try {
      const tokens = await login({ email, password });
      setSession(tokens.accessToken, tokens.sessionId);
      navigate(params.has("returnTo") ? safeReturnTo(params.get("returnTo")) : "/dashboard", {
        replace: true,
      });
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : t("pages.loginFailed"));
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AuthShell
      title={t("pages.signIn")}
      description={t("pages.accessYourDevicesAndOperationalConsole")}
    >
      {params.get("reason") === "expired" ? (
        <p role="status">{t("pages.yourSessionExpiredSignInToReturnToYourTask")}</p>
      ) : null}
      <form className="form-stack" onSubmit={onSubmit}>
        <label>
          {t("pages.email")}{" "}
          <input
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            type="email"
            autoComplete="email"
            required
          />
        </label>
        <PasswordField
          label={t("pages.password")}
          value={password}
          onChange={setPassword}
          disabled={isSubmitting}
        />
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        <button className="primary-button" type="submit" disabled={isSubmitting}>
          {isSubmitting ? t("pages.signingIn") : t("pages.signIn")}
        </button>
      </form>
      <Link className="auth-link" to="/register">
        {t("pages.register")}
      </Link>
      <Link className="auth-link auth-link-secondary" to="/forgot-password">
        {t("pages.forgotPassword")}
      </Link>
    </AuthShell>
  );
}
