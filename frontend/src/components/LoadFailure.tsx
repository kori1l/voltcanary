import { useTranslation } from "react-i18next";

/** A failed read that leaves part of the screen without data, with a way to repeat the read. */
export function LoadFailure({ message, onRetry }: { message: string; onRetry: () => void }) {
  const { t } = useTranslation();
  return (
    <p role="alert">
      {message}{" "}
      <button type="button" className="ghost-button" onClick={onRetry}>
        {t("components.retry")}
      </button>
    </p>
  );
}
