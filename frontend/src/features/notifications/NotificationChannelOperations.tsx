import { codeLabel } from "../../shared/codeLabel";
import { CommandPhase, useEntityCommands } from "../../components/useEntityCommands";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import {
  NotificationAttemptResponseStatus,
  getNotificationChannelDiagnostics,
  NotificationAttemptResponse,
  NotificationChannelDiagnosticsResponse,
  NotificationChannelResponse,
  testNotificationChannel,
} from "../../alerts/notificationsApi";
import { activeLanguage, t } from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState, useEffectEvent } from "react";
import { CommandFeedback } from "../../components/CommandFeedback";
import { sanitizeApiMessage } from "../../api/client";

interface NotificationChannelOperationsProps {
  channel: NotificationChannelResponse;
  disabled?: boolean;
}

export function NotificationChannelOperations({
  channel,
  disabled = false,
}: NotificationChannelOperationsProps) {
  const { t } = useTranslation();
  const [diagnostics, setDiagnostics] = useState<NotificationChannelDiagnosticsResponse | null>(
    null,
  );
  const [attempt, setAttempt] = useState<NotificationAttemptResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const commands = useEntityCommands();
  const isTesting = commands.isBlocked(`test:${channel.id}`);
  const [error, setError] = useState<string | null>(null);

  const loadChannel = useEffectEvent(loadDiagnostics);
  useTriggeredEffect([channel.id], [], () => void loadChannel());

  async function loadDiagnostics() {
    setIsLoading(true);
    setError(null);
    try {
      setDiagnostics(await getNotificationChannelDiagnostics(channel.id));
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("features.failedToLoadChannelDiagnostics"),
      );
    } finally {
      setIsLoading(false);
    }
  }

  async function runTestDelivery() {
    await commands.run(`test:${channel.id}`, {
      label: t("features.deliveryTestValue", { value0: channel.name }),
      nonIdempotent: true,
      mutate: () =>
        testNotificationChannel(channel.id, {
          sample: {
            title: t("features.valueDeliveryCheck", { value0: channel.name }),
            description: t("features.operatorTriggeredNotificationDeliveryTest"),
            alertType: "NOTIFICATION_TEST",
            severity: "INFO",
          },
        }),
      onCommitted: setAttempt,
      refresh: async () => {
        setDiagnostics(await getNotificationChannelDiagnostics(channel.id));
      },
    });
  }

  const health = diagnostics
    ? healthLabel(diagnostics)
    : isLoading
      ? t("features.loadingDiagnostics")
      : t("features.diagnosticsUnavailable");
  const currentAttemptStatus = attempt?.status ?? diagnostics?.lastTestAttemptStatus ?? null;

  return (
    <div className="notification-channel-operations">
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes[`test:${channel.id}`]?.phase === CommandPhase.UNKNOWN_RESULT &&
      diagnostics?.lastTestAttemptId ? (
        <div className="status-note">
          <p>
            <Trans
              i18nKey="features.reviewTheRecordedTestAttemptThisDoesNotEstablish"
              values={{
                value0: diagnostics.lastTestAttemptId,
                value1: diagnostics.lastTestAttemptStatus,
              }}
            />
          </p>
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              commands.reconcile(`test:${channel.id}`, {
                id: diagnostics.lastTestAttemptId,
                status: diagnostics.lastTestAttemptStatus,
              })
            }
          >
            {t("features.confirmReviewedTestAttempt")}
          </button>
        </div>
      ) : null}
      <div className="notification-health-strip">
        <span className={`status-pill status-${healthTone(diagnostics)}`}>{health}</span>
        <span>
          {!diagnostics
            ? t("features.adapterStatusUnknown")
            : diagnostics.adapterRegistered === false
              ? t("features.adapterUnavailable")
              : t("features.adapterReady")}
        </span>
        <span>
          <Trans
            i18nKey="features.queueFailed"
            values={{
              value0: diagnostics
                ? diagnostics.pendingCount + diagnostics.retryingCount
                : t("devices.unknown"),
              value1: diagnostics?.failedCount ?? t("devices.unknown"),
            }}
          />
        </span>
        <span>{lastActivity(diagnostics)}</span>
      </div>
      {currentAttemptStatus ? (
        <div className="notification-test-result">
          <strong>
            <Trans
              i18nKey="features.lastTest2"
              values={{ value0: codeLabel(currentAttemptStatus) }}
            />
          </strong>
          {attempt?.retryExhausted || diagnostics?.lastTestRetryExhausted ? (
            <span>{t("features.retriesExhausted")}</span>
          ) : null}
          {attempt?.nextAttemptAt &&
          attempt.status === NotificationAttemptResponseStatus.RETRYING ? (
            <span>
              <Trans
                i18nKey="features.nextRetry2"
                values={{ value0: formatDate(attempt.nextAttemptAt) }}
              />
            </span>
          ) : null}
          {attempt?.lastErrorCode ? <span>{sanitizeApiMessage(attempt.lastErrorCode)}</span> : null}
          {attempt?.providerResponseSummary ? (
            <span>{sanitizeApiMessage(attempt.providerResponseSummary)}</span>
          ) : null}
        </div>
      ) : null}
      {error ? <div className="error-message account-message">{error}</div> : null}
      <div className="action-row">
        <button
          className="ghost-button"
          type="button"
          onClick={() => void loadDiagnostics()}
          disabled={disabled || isLoading || isTesting}
        >
          {t("features.refreshHealth")}
        </button>
        <button
          className="ghost-button"
          type="button"
          onClick={() => void runTestDelivery()}
          disabled={disabled || isTesting}
        >
          {isTesting ? t("features.testing") : t("features.sendTest")}
        </button>
      </div>
    </div>
  );
}

function healthLabel(diagnostics: NotificationChannelDiagnosticsResponse) {
  if (!diagnostics.enabled) {
    return t("features.disabled");
  }
  if (!diagnostics.adapterRegistered) {
    return t("features.unsupported");
  }
  if (diagnostics.retryingCount > 0) {
    return t("features.retrying");
  }
  if (diagnostics.failedCount > 0 && !diagnostics.lastSuccessfulDeliveryAt) {
    return t("features.failing");
  }
  return t("features.ready");
}

function healthTone(diagnostics: NotificationChannelDiagnosticsResponse | null) {
  if (!diagnostics) {
    return "neutral";
  }
  if (!diagnostics.enabled || !diagnostics.adapterRegistered || diagnostics.failedCount > 0) {
    return "warning";
  }
  if (diagnostics.retryingCount > 0 || diagnostics.pendingCount > 0) {
    return "pending";
  }
  return "success";
}

function lastActivity(diagnostics: NotificationChannelDiagnosticsResponse | null) {
  if (!diagnostics) {
    return t("features.noActivity");
  }
  if (diagnostics.lastFailureAt) {
    return t("features.lastFailureValue", { value0: formatDate(diagnostics.lastFailureAt) });
  }
  if (diagnostics.lastSuccessfulDeliveryAt) {
    return t("features.lastSuccessValue", {
      value0: formatDate(diagnostics.lastSuccessfulDeliveryAt),
    });
  }
  return t("features.noDeliveriesYet");
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat(activeLanguage(), {
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  }).format(new Date(value));
}
