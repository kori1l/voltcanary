import { codeLabel } from "../../shared/codeLabel";
import { ALL_FILTER, UNRESOLVED_FILTER } from "../../shared/filterValues";
import { AlertResponseStatus } from "../../alerts/alertsApi";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { useDeviceAlertsWorkspace } from "./useDeviceAlertsWorkspace";
import { formatShortDateTime } from "./deviceDetailsFormatting";

export function DeviceAlertsPanel({
  alerts,
}: {
  alerts: ReturnType<typeof useDeviceAlertsWorkspace>;
}) {
  const { t } = useTranslation();
  const {
    deviceAlerts,
    deviceAlertStatusFilter,
    setDeviceAlertStatusFilter,
    setShowAllDeviceAlerts,
    filteredDeviceAlerts,
    visibleDeviceAlerts,
    updateDeviceAlert,
  } = alerts;
  return (
    <section className="panel device-alerts-panel">
      <div className="section-header">
        <div>
          <h2>{t("devices.deviceAlerts")}</h2>
          <p>
            <Trans
              i18nKey="devices.shownFromAlertsForThisDevice"
              values={{ value0: filteredDeviceAlerts.length, value1: deviceAlerts.length }}
            />
          </p>
        </div>
        <div className="action-row">
          <select
            aria-label={t("devices.deviceAlertStatus")}
            value={deviceAlertStatusFilter}
            onChange={(event) => setDeviceAlertStatusFilter(event.target.value)}
          >
            <option value={UNRESOLVED_FILTER}>{t("devices.activeOnly")}</option>
            <option value={ALL_FILTER}>{t("devices.allStatuses")}</option>
            <option value={AlertResponseStatus.OPEN}>{t("devices.open")}</option>
            <option value={AlertResponseStatus.ACKNOWLEDGED}>{t("devices.acknowledged")}</option>
            <option value={AlertResponseStatus.RESOLVED}>{t("devices.resolved")}</option>
          </select>
          <Link className="ghost-button button-link" to="/alerts">
            {t("devices.allAlerts")}
          </Link>
        </div>
      </div>
      <div className="alert-summary-counts device-alert-summary-counts">
        <article>
          <strong>
            {alerts.resource.data === null
              ? t("aiAgent.unavailable")
              : deviceAlerts.filter((alert) => alert.status === AlertResponseStatus.OPEN).length}
          </strong>
          <span>{t("devices.open")}</span>
        </article>
        <article>
          <strong>
            {alerts.resource.data === null
              ? t("aiAgent.unavailable")
              : deviceAlerts.filter((alert) => alert.status === AlertResponseStatus.ACKNOWLEDGED)
                  .length}
          </strong>
          <span>{t("devices.acknowledged")}</span>
        </article>
        <article>
          <strong>
            {alerts.resource.data === null
              ? t("aiAgent.unavailable")
              : deviceAlerts.filter((alert) => alert.status === AlertResponseStatus.RESOLVED)
                  .length}
          </strong>
          <span>{t("devices.resolved")}</span>
        </article>
      </div>
      {filteredDeviceAlerts.length > 0 ? (
        <div className="device-alert-list">
          <div className="device-alert-row device-alert-row-head">
            <span>{t("devices.created")}</span>
            <span>{t("devices.alert")}</span>
            <span>{t("devices.severity")}</span>
            <span>{t("devices.status")}</span>
            <span>{t("devices.action")}</span>
          </div>
          {visibleDeviceAlerts.map((alert) => (
            <article
              className={`device-alert-row severity-${alert.severity.toLowerCase()}`}
              key={alert.id}
            >
              <span>{formatShortDateTime(alert.createdAt)}</span>
              <div>
                <strong>{alert.title || codeLabel(alert.alertType)}</strong>
                <small>
                  {alert.description ||
                    t("devices.theDeviceBehaviorMovedOutsideItsRecentNormalRange")}
                </small>
              </div>
              <span>{codeLabel(alert.severity)}</span>
              <span>{codeLabel(alert.status)}</span>
              <div className="action-row">
                {alert.status === AlertResponseStatus.OPEN ? (
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() => void updateDeviceAlert(alert.id, "ack")}
                  >
                    {t("devices.acknowledge")}
                  </button>
                ) : null}
                {alert.status === AlertResponseStatus.ACKNOWLEDGED ? (
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() => void updateDeviceAlert(alert.id, "resolve")}
                  >
                    {t("devices.resolve")}
                  </button>
                ) : null}
                {alert.status === AlertResponseStatus.RESOLVED ? (
                  <span className="muted-text">{t("devices.done")}</span>
                ) : null}
              </div>
            </article>
          ))}
          {filteredDeviceAlerts.length > visibleDeviceAlerts.length ? (
            <button
              className="ghost-button"
              type="button"
              onClick={() => setShowAllDeviceAlerts(true)}
            >
              <Trans
                i18nKey="devices.showAllAlerts"
                values={{ value0: filteredDeviceAlerts.length }}
              />
            </button>
          ) : null}
        </div>
      ) : alerts.resource.data !== null ? (
        <div className="empty-state">
          <strong>{t("devices.noDeviceAlertsMatchThisFilter")}</strong>
          <span>{t("devices.thresholdEventsCanStillAppearInTelemetryButNoAlert")}</span>
        </div>
      ) : null}
    </section>
  );
}
