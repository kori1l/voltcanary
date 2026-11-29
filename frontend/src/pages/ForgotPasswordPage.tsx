import { useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { forgotPassword } from "../auth/authApi";
import { AuthShell } from "../auth/AuthShell";

export function ForgotPasswordPage() {
  const { t } = useTranslation();
  const [email, setEmail] = useState("");
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting) return;
    setMessage(null);
    setError(null);
    setIsSubmitting(true);
    try {
      await forgotPassword(email);
      setMessage(t("pages.ifThisEmailIsEligibleForRecoveryAReset"));
    } catch {
      setError(t("pages.couldNotConfirmRecoveryCheckTheConfiguredDeliveryInstructions"));
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AuthShell
      title={t("pages.resetPassword")}
      description={t("pages.requestARecoveryTokenUsingYourAccountEmail")}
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
          />
        </label>
        {message ? (
          <div className="success-message" role="status">
            {message}
          </div>
        ) : null}
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        <button className="primary-button" type="submit" disabled={isSubmitting}>
          {isSubmitting ? t("pages.requesting") : t("pages.requestResetToken")}
        </button>
      </form>
      <Link className="auth-link" to="/reset-password">
        {t("pages.iHaveAToken")}
      </Link>
      <Link className="auth-link auth-link-secondary" to="/login">
        {t("pages.backToSignIn")}
      </Link>
    </AuthShell>
  );
}
