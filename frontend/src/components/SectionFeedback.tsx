import { ResourceStatus, type SectionResource } from "./useSectionResource";
import { isOneOf } from "../shared/valueMembership";
import { Trans, useTranslation } from "react-i18next";
import { EvidenceAge } from "./EvidenceAge";

export function SectionFeedback({
  resource,
  label,
  onRetry,
  emptyMessage,
  showFreshness = false,
  context,
}: {
  resource: SectionResource<unknown>;
  label: string;
  onRetry?: () => void;
  emptyMessage?: string;
  showFreshness?: boolean;
  context?: string;
}) {
  const { t } = useTranslation();
  const showTimestamp = Boolean(
    resource.receivedAt &&
    (showFreshness || resource.status === ResourceStatus.STALE || resource.refreshing),
  );
  if (
    !isOneOf(resource.status, [
      ResourceStatus.IDLE,
      ResourceStatus.LOADING,
      ResourceStatus.WAITING_DEPENDENCY,
    ]) &&
    !resource.error &&
    !showTimestamp &&
    !(resource.status === ResourceStatus.EMPTY && emptyMessage)
  )
    return null;
  return (
    <div className="section-feedback" aria-busy={resource.refreshing}>
      {resource.status === ResourceStatus.LOADING ? (
        <p role="status">
          <Trans i18nKey="components.loading" values={{ value0: label }} />
        </p>
      ) : null}
      {resource.status === ResourceStatus.IDLE ? (
        <p>
          <Trans i18nKey="components.notRequested2" values={{ value0: label }} />
        </p>
      ) : null}
      {resource.status === ResourceStatus.WAITING_DEPENDENCY ? (
        <p>
          <Trans i18nKey="components.waitingForDependency2" values={{ value0: label }} />
        </p>
      ) : null}
      {showTimestamp ? (
        <small>
          {label} {t("components.lastRefreshed")} <EvidenceAge value={resource.receivedAt} />
          {resource.refreshing ? t("components.refreshing") : ""}
        </small>
      ) : null}
      {resource.error ? (
        <div
          className={resource.status === ResourceStatus.STALE ? "warning-message" : "error-message"}
          role="alert"
          aria-label={
            context ? t("components.valueForValue", { value0: label, value1: context }) : undefined
          }
        >
          <strong>
            {label}:{" "}
            {resource.status === ResourceStatus.STALE
              ? t("components.showingStaleData")
              : t("components.unavailable")}
            .
          </strong>{" "}
          {resource.error}
          {onRetry ? (
            <button
              type="button"
              className="ghost-button"
              aria-label={
                context
                  ? t("components.retryValueForValue", { value0: label, value1: context })
                  : undefined
              }
              onClick={onRetry}
              disabled={resource.refreshing}
            >
              <Trans i18nKey="components.retry2" values={{ value0: label }} />
            </button>
          ) : null}
        </div>
      ) : null}
      {resource.status === ResourceStatus.EMPTY && emptyMessage ? (
        <p className="empty-state" role="status">
          {emptyMessage}
        </p>
      ) : null}
    </div>
  );
}
