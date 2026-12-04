import { AlertResponseStatus } from "../../alerts/alertsApi";
import { t } from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { AlertResponse, AlertRule, NotificationAttemptResponse } from "../../alerts/alertsApi";
import { Device } from "../../devices/devicesApi";
import { SectionFeedback } from "../../components/SectionFeedback";
import { initialResource, type SectionResource } from "../../components/useSectionResource";
import { useEvidenceClock } from "../../components/useEvidenceClock";

export function AlertInbox({
  alerts,
  deviceById,
  locationById,
  ruleById,
  attemptsByAlert,
  expandedAttempts,
  onRetryAttempts,
  onAttempts,
  onUpdate,
  isPending = () => false,
}: {
  alerts: AlertResponse[];
  deviceById: Map<string, Device>;
  locationById: Map<string, string>;
  ruleById: Map<string, AlertRule>;
  attemptsByAlert: Record<string, SectionResource<NotificationAttemptResponse[]>>;
  expandedAttempts: Record<string, boolean>;
  onRetryAttempts: (alertId: string) => Promise<void>;
  onAttempts: (alertId: string) => Promise<void>;
  onUpdate: (alertId: string, action: "ack" | "resolve") => Promise<void>;
  isPending?: (alertId: string, action: "ack" | "resolve") => boolean;
}) {
  const { t } = useTranslation();
  useEvidenceClock();
  return (
    <section className="panel alert-inbox-panel">
      <div className="section-header">
        <div>
          <h2>{t("features.inbox")}</h2>
          <p>
            <Trans
              i18nKey="features.alertsInTheCurrentFilters2"
              values={{ value0: alerts.length }}
            />
          </p>
        </div>
      </div>
      {alerts.length === 0 ? (
        <p className="muted-text">{t("features.noAlerts")}</p>
      ) : (
        <div className="alert-inbox-list">
          <div className="alert-inbox-row alert-inbox-head">
            <span>{t("devices.severity")}</span>
            <span>{t("devices.status")}</span>
            <span>{t("devices.alert")}</span>
            <span>{t("devices.device")}</span>
            <span>{t("features.rule")}</span>
            <span>{t("features.age")}</span>
            <span>{t("features.actions")}</span>
          </div>
          {alerts.map((alert) => {
            const device = deviceById.get(alert.deviceId);
            const location = device ? locationById.get(device.locationId ?? "") : null;
            const rule = alert.ruleId ? ruleById.get(alert.ruleId) : null;
            const attempts =
              attemptsByAlert[alert.id] ?? initialResource<NotificationAttemptResponse[]>();
            return (
              <article
                className={`alert-inbox-item severity-${alert.severity.toLowerCase()}`}
                key={alert.id}
              >
                <div className="alert-inbox-row">
                  <span
                    className={`status-pill severity-pill severity-${alert.severity.toLowerCase()}`}
                  >
                    {formatEnum(alert.severity)}
                  </span>
                  <span className={`status-pill alert-status-${alert.status.toLowerCase()}`}>
                    {formatEnum(alert.status)}
                  </span>
                  <div className="alert-inbox-main">
                    <strong>{formatAlertTitle(alert)}</strong>
                    <span>{formatAlertDescription(alert)}</span>
                  </div>
                  <div className="alert-inbox-main">
                    <strong>{device?.name ?? t("features.unknownDevice")}</strong>
                    <span>{location ?? t("features.noLocation")}</span>
                  </div>
                  <div className="alert-inbox-main">
                    <strong>{rule?.name ?? formatRuleLabel(alert.ruleId)}</strong>
                    <span>
                      {rule ? formatEnum(rule.ruleType) : t("features.ruleDetailsUnavailable")}
                    </span>
                  </div>
                  <span>{formatRelativeAge(alert.createdAt)}</span>
                  <div className="action-row alert-row-actions">
                    <Link className="ghost-button button-link" to={`/devices/${alert.deviceId}`}>
                      {t("devices.device")}
                    </Link>
                    <Link className="ghost-button button-link" to={telemetryLink(alert, rule)}>
                      {t("devices.telemetry")}
                    </Link>
                    {alert.ruleId ? (
                      <Link
                        className="ghost-button button-link"
                        to={`/alerts?ruleId=${encodeURIComponent(alert.ruleId)}`}
                      >
                        {t("features.rule")}
                      </Link>
                    ) : null}
                    <button
                      className="ghost-button"
                      type="button"
                      aria-label={t("features.valueDeliveryAttemptsForValue", {
                        value0: expandedAttempts[alert.id] ? t("auth.hide") : t("features.review"),
                        value1: alert.title,
                      })}
                      onClick={() => void onAttempts(alert.id)}
                    >
                      {expandedAttempts[alert.id] ? t("auth.hide") : t("features.details")}
                    </button>
                    {alert.status === AlertResponseStatus.OPEN ? (
                      <button
                        className="primary-button"
                        type="button"
                        aria-label={t("features.acknowledgeValue", { value0: alert.title })}
                        disabled={isPending(alert.id, "ack")}
                        onClick={() => void onUpdate(alert.id, "ack")}
                      >
                        {t("devices.acknowledge")}
                      </button>
                    ) : null}
                    {alert.status === AlertResponseStatus.ACKNOWLEDGED ? (
                      <button
                        className="primary-button"
                        type="button"
                        aria-label={t("features.resolveValue", { value0: alert.title })}
                        disabled={isPending(alert.id, "resolve")}
                        onClick={() => void onUpdate(alert.id, "resolve")}
                      >
                        {t("devices.resolve")}
                      </button>
                    ) : null}
                  </div>
                </div>
                {alert.status === AlertResponseStatus.RESOLVED ? (
                  <p className="resolution-reason">
                    <Trans
                      i18nKey="features.resolutionReason2"
                      values={{ value0: alert.resolutionReason || t("features.noReasonRecorded") }}
                      components={{ part0: <strong /> }}
                    />
                  </p>
                ) : null}
                {expandedAttempts[alert.id] ? (
                  <div className="alert-inbox-details">
                    <p className="status-note">
                      <Trans
                        i18nKey="features.assigneeAssignmentChangesAreUnavailableInTheCurrentApi"
                        values={{
                          value0: alert.assignedTo
                            ? t("features.recordedByTheServer")
                            : t("devices.unassigned"),
                        }}
                      />
                    </p>
                    <AlertTrace alert={alert} />
                    <NotificationAttempts
                      resource={attempts}
                      onRetry={() => void onRetryAttempts(alert.id)}
                    />
                  </div>
                ) : null}
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}

function AlertTrace({ alert }: { alert: AlertResponse }) {
  const { t } = useTranslation();
  const items = [
    [t("devices.alert"), alert.id],
    [t("pages.device"), alert.deviceId],
    [t("features.assignee2"), alert.assignedTo],
    [t("devices.source"), alert.sourceEventId],
    [t("features.anomaly"), alert.anomalyId],
    [t("devices.risk2"), alert.riskScoreId],
    [t("features.rule"), alert.ruleId],
    ["Window", formatWindow(alert.calculationWindowStart, alert.calculationWindowEnd)],
    [t("features.input"), alert.calculationInputHash],
  ].filter(([, value]) => value);
  if (items.length === 0) {
    return null;
  }
  return (
    <details>
      <summary>{t("features.evidenceIdentifiersAndInterval")}</summary>
      <dl className="alert-trace-list">
        {items.map(([label, value]) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
    </details>
  );
}

function NotificationAttempts({
  resource,
  onRetry,
}: {
  resource: SectionResource<NotificationAttemptResponse[]>;
  onRetry: () => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="notification-attempts">
      <SectionFeedback
        resource={resource}
        label={t("features.deliveryAttempts")}
        onRetry={onRetry}
        emptyMessage={t("features.noDeliveryAttemptsRecorded")}
      />
      {resource.data?.map((attempt) => (
        <div className="notification-attempt-row" key={attempt.id}>
          <span>{formatEnum(attempt.channelType)}</span>
          <strong>{formatEnum(attempt.status)}</strong>
          <span>
            {attempt.lastErrorCode ||
              attempt.providerResponseSummary ||
              formatShortDateTime(attempt.createdAt)}
          </span>
        </div>
      ))}
    </div>
  );
}

function formatAlertTitle(alert: AlertResponse) {
  return alert.title || formatEnum(alert.alertType);
}

function formatAlertDescription(alert: AlertResponse) {
  if (alert.description) {
    return alert.description;
  }
  if (alert.alertType.includes("POWER")) {
    return t("features.powerWasAboveTheNormalRangeundefined");
  }
  return t("devices.theDeviceBehaviorMovedOutsideItsRecentNormalRange");
}

function telemetryLink(alert: AlertResponse, rule?: AlertRule | null) {
  const params = new URLSearchParams();
  params.set("tab", "telemetry");
  params.set("metric", rule?.metric || inferAlertMetric(alert));
  params.set("alertId", alert.id);
  const windowStart = alert.calculationWindowStart ?? offsetIso(alert.createdAt, -15);
  const windowEnd = alert.calculationWindowEnd ?? offsetIso(alert.createdAt, 15);
  params.set("from", windowStart);
  params.set("to", windowEnd);
  return `/devices/${alert.deviceId}?${params.toString()}`;
}

function inferAlertMetric(alert: AlertResponse) {
  const value = `${alert.alertType} ${alert.title} ${alert.description}`.toLowerCase();
  if (value.includes("voltage")) {
    return "voltageV";
  }
  if (value.includes("current")) {
    return "currentA";
  }
  if (value.includes("energy") || value.includes("consumption")) {
    return "energyWh";
  }
  return "activePowerW";
}

function offsetIso(value: string, minutes: number) {
  return new Date(new Date(value).getTime() + minutes * 60 * 1000).toISOString();
}

function formatRuleLabel(ruleId?: string | null) {
  return ruleId ? shortId(ruleId) : t("features.noRule");
}

export function formatRuleScope(rule: AlertRule) {
  if (rule.scopeType === "DEVICE_TYPE" && rule.deviceType) {
    return t("features.deviceTypeValue", { value0: formatEnum(rule.deviceType) });
  }
  if ((rule.scopeType === "LOCATION" || rule.scopeType === "DEVICE") && rule.scopeId) {
    return `${formatEnum(rule.scopeType)} ${shortId(rule.scopeId)}`;
  }
  return formatEnum(rule.scopeType);
}

export function severityRank(value: string) {
  const normalized = value.toUpperCase();
  if (normalized === "CRITICAL") {
    return 4;
  }
  if (normalized === "HIGH") {
    return 3;
  }
  if (normalized === "WARNING" || normalized === "MEDIUM") {
    return 2;
  }
  if (normalized === "INFO" || normalized === "LOW") {
    return 1;
  }
  return 0;
}

export function formatEnum(value: string) {
  return value
    .toLowerCase()
    .split(/[_\s-]+/)
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}

export function fixKnownTypos(value: string) {
  return value.replace(/\bKithen\b/gi, "Kitchen");
}

export function formatShortDateTime(value: string) {
  return new Date(value).toLocaleString([], {
    month: "short",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
  });
}

function formatRelativeAge(value: string) {
  const deltaSeconds = Math.max(0, Math.floor((Date.now() - new Date(value).getTime()) / 1000));
  if (deltaSeconds < 60) {
    return `${deltaSeconds}s`;
  }
  const deltaMinutes = Math.floor(deltaSeconds / 60);
  if (deltaMinutes < 60) {
    return `${deltaMinutes}m`;
  }
  const deltaHours = Math.floor(deltaMinutes / 60);
  if (deltaHours < 48) {
    return `${deltaHours}h`;
  }
  return `${Math.floor(deltaHours / 24)}d`;
}

function shortId(value?: string | null) {
  return value ? value.slice(0, 8) : null;
}

function formatWindow(start?: string | null, end?: string | null) {
  if (!start || !end) {
    return null;
  }
  return `${formatShortDateTime(start)} - ${formatShortDateTime(end)}`;
}
