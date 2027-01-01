import { useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import { Link } from "react-router-dom";
import { confirmEmailVerification, requestEmailVerification } from "../auth/authApi";
import { AuthShell } from "../auth/AuthShell";
import { useIncomingToken } from "../auth/useIncomingToken";
import { tokenErrorMessage } from "../auth/tokenErrorMessage";

export function VerifyEmailPage() {
  const { t } = useTranslation();
  const { token, setToken, fromLink } = useIncomingToken();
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
      const response = await confirmEmailVerification(token);
      setMessage(response.message);
    } catch (requestError) {
      setError(tokenErrorMessage(requestError, t("pages.verifyYourEmail")));
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <AuthShell
      title={t("pages.verifyEmail")}
      description={t("pages.useAVerificationLinkOrEnterItsTokenTokenRequests")}
    >
      <form className="form-stack" onSubmit={onSubmit}>
        <details open={!fromLink}>
          <summary>
            {fromLink
              ? t("pages.verificationTokenReceivedFromLinkManualOverride")
              : t("pages.enterVerificationTokenManually")}
          </summary>
          <label>
            {t("pages.verificationToken")}{" "}
            <input
              value={token}
              onChange={(event) => setToken(event.target.value)}
              autoComplete="one-time-code"
              required
            />
          </label>
        </details>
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
          {isSubmitting ? t("pages.verifying") : t("pages.verifyEmail")}
        </button>
      </form>
      <details className="auth-recovery">
        <summary>{t("pages.requestANewVerificationToken")}</summary>
        <form
          className="form-stack"
          onSubmit={async (event) => {
            event.preventDefault();
            if (isSubmitting) return;
            setIsSubmitting(true);
            setError(null);
            setMessage(null);
            try {
              await requestEmailVerification(email);
              setMessage(t("pages.ifEligibleANewVerificationTokenHasBeenRequested"));
            } catch {
              setError(t("pages.couldNotRequestVerificationPleaseTryAgainLater"));
            } finally {
              setIsSubmitting(false);
            }
          }}
        >
          <label>
            {t("pages.email")}{" "}
            <input
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(event) => setEmail(event.target.value)}
            />
          </label>
          <button className="ghost-button" disabled={isSubmitting}>
            {t("pages.requestToken")}
          </button>
        </form>
      </details>
      <Link className="auth-link" to="/login">
        {t("pages.backToSignIn")}
      </Link>
    </AuthShell>
  );
}
