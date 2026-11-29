import { Trans, useTranslation } from "react-i18next";
import type { CommandOutcome } from "./useEntityCommands";
export function CommandFeedback({
  outcomes,
  onRetryRead,
}: {
  outcomes: Record<string, CommandOutcome>;
  onRetryRead: (key: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  const visible = Object.entries(outcomes).filter(([, outcome]) => outcome.phase !== "idle");
  if (!visible.length) return null;
  return (
    <div className="command-feedback" aria-live="polite">
      {visible.map(([key, outcome]) => (
        <div
          key={key}
          className={outcome.phase === "committed" ? "success-message" : "status-note"}
          role="status"
        >
          <strong>{outcome.label}: </strong>
          {outcome.phase === "committed"
            ? t("components.saved")
            : outcome.phase === "unknown-result"
              ? t("components.resultUnknown")
              : outcome.phase === "failed"
                ? t("components.notAccepted")
                : outcome.phase === "reviewing"
                  ? t("components.reviewRequired")
                  : t("components.submitting")}
          {outcome.error ? <p>{outcome.error}</p> : null}
          {outcome.refreshError ? <p>{outcome.refreshError}</p> : null}
          {outcome.fieldErrors ? (
            <ul>
              {Object.entries(outcome.fieldErrors).map(([field, message]) => (
                <li key={field}>
                  {field}: {message}
                </li>
              ))}
            </ul>
          ) : null}
          {outcome.code ? (
            <details>
              <summary>{t("components.diagnostics")}</summary>
              <code>{outcome.code}</code>
            </details>
          ) : null}
          {outcome.phase === "committed" &&
          outcome.result &&
          typeof outcome.result === "object" &&
          "id" in outcome.result &&
          typeof outcome.result.id === "string" &&
          /^[a-zA-Z0-9_-]{1,128}$/.test(outcome.result.id) ? (
            <p>
              <Trans
                i18nKey="components.recordId2"
                values={{ value0: outcome.result.id }}
                components={{ part0: <code /> }}
              />
            </p>
          ) : null}
          {outcome.phase === "unknown-result" || outcome.refreshError ? (
            <button type="button" className="ghost-button" onClick={() => void onRetryRead(key)}>
              {t("components.refreshRecords")}
            </button>
          ) : null}
        </div>
      ))}
    </div>
  );
}
