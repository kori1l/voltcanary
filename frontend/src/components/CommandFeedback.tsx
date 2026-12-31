import { CommandPhase, type CommandOutcome } from "./useEntityCommands";
import { Trans, useTranslation } from "react-i18next";
export function CommandFeedback({
  outcomes,
  onRetryRead,
}: {
  outcomes: Record<string, CommandOutcome>;
  onRetryRead: (key: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  const visible = Object.entries(outcomes).filter(
    ([, outcome]) => outcome.phase !== CommandPhase.IDLE,
  );
  if (!visible.length) return null;
  return (
    <div className="command-feedback" aria-live="polite">
      {visible.map(([key, outcome]) => (
        <div
          key={key}
          className={outcome.phase === CommandPhase.COMMITTED ? "success-message" : "status-note"}
          role="status"
        >
          <strong>{outcome.label}: </strong>
          {outcome.phase === CommandPhase.COMMITTED
            ? t("components.saved")
            : outcome.phase === CommandPhase.UNKNOWN_RESULT
              ? t("components.resultUnknown")
              : outcome.phase === CommandPhase.FAILED
                ? t("components.notAccepted")
                : outcome.phase === CommandPhase.REVIEWING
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
          {outcome.phase === CommandPhase.COMMITTED &&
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
          {outcome.phase === CommandPhase.UNKNOWN_RESULT || outcome.refreshError ? (
            <button type="button" className="ghost-button" onClick={() => void onRetryRead(key)}>
              {t("components.refreshRecords")}
            </button>
          ) : null}
        </div>
      ))}
    </div>
  );
}
