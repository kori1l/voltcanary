import { codeLabel } from "../shared/codeLabel";
import { ResourceStatus } from "../components/useSectionResource";
import { AlertSeverity } from "../alerts/alertRuleContract";
import { isOneOf } from "../shared/valueMembership";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { PageHeader } from "../components/PageHeader";
import { SectionFeedback } from "../components/SectionFeedback";
import { TimeDisplay } from "../components/TimeDisplay";
import { isFreshSignal, useFleetDashboard } from "../features/dashboard/useFleetDashboard";
import { useEvidenceClock } from "../components/useEvidenceClock";
import { ReadRefresh } from "../components/ReadRefresh";

export function DashboardPage() {
  const { t } = useTranslation();
  const fleet = useFleetDashboard();
  useEvidenceClock();
  const locationById = new Map(
    (fleet.locations.data ?? []).map((location) => [location.id, location.name]),
  );
  const freshSignals = fleet.signals.data?.some((signal) => signal.error)
    ? undefined
    : fleet.signals.data?.filter((signal) => isFreshSignal(signal.telemetry)).length;
  return (
    <>
      <PageHeader
        title={t("pages.dashboard")}
        description={t("pages.fleetInventoryAndEvidenceRequiringAttention")}
        actions={
          <button
            className="ghost-button"
            onClick={() => void fleet.reload()}
            disabled={fleet.inventory.refreshing || fleet.alerts.refreshing}
          >
            {t("pages.refreshDashboard")}
          </button>
        }
      />
      <ReadRefresh scope="fleet-dashboard" refresh={fleet.reload} />
      <section className="metric-grid">
        <MetricCard
          label={t("pages.registeredDevicesUpTo200")}
          value={fleet.inventory.data?.length}
          stale={fleet.inventory.status === ResourceStatus.STALE}
        />
        <MetricCard
          label={t("pages.freshSignalsValueChecked", {
            value0: fleet.signals.data?.length ?? t("devices.unknown"),
          })}
          value={freshSignals}
          stale={fleet.signals.status === ResourceStatus.STALE}
        />
        <MetricCard
          label={t("pages.activeAlertsUpTo100")}
          value={fleet.alerts.data ? fleet.attention.length : undefined}
          stale={fleet.alerts.status === ResourceStatus.STALE}
        />
        <MetricCard
          label={t("pages.highPriorityAlerts")}
          value={
            fleet.alerts.data
              ? fleet.attention.filter((alert) =>
                  isOneOf(alert.severity, [AlertSeverity.CRITICAL, AlertSeverity.HIGH]),
                ).length
              : undefined
          }
          stale={fleet.alerts.status === ResourceStatus.STALE}
        />
      </section>
      <SectionFeedback
        resource={fleet.inventory}
        label={t("pages.inventory")}
        onRetry={() => void fleet.reloadInventory()}
        emptyMessage={t("pages.noDevicesRegisteredAddADeviceToBegin")}
      />
      <section className="content-grid dashboard-grid">
        <section className="panel">
          <div className="section-header">
            <h2>{t("pages.currentAttention")}</h2>
            <Link className="ghost-button button-link" to="/alerts">
              {t("pages.openAlerts")}
            </Link>
          </div>
          <SectionFeedback
            resource={fleet.alerts}
            label={t("app.alerts")}
            onRetry={() => void fleet.reloadAlerts()}
            emptyMessage={t("pages.noAlertsReportedInTheLoadedCohort")}
          />
          {fleet.attention.slice(0, 5).map((alert) => (
            <article
              key={alert.id}
              className={`alert-card severity-${alert.severity.toLowerCase()}`}
            >
              <strong>{alert.title || codeLabel(alert.alertType)}</strong>
              <p>
                {codeLabel(alert.severity)} · {codeLabel(alert.status)} ·{" "}
                <TimeDisplay value={alert.createdAt} />
              </p>
              <p>{alert.description}</p>
              <Link
                className="ghost-button button-link"
                to={`/devices/${alert.deviceId}?tab=alerts`}
              >
                {t("pages.reviewDeviceAlert")}
              </Link>
            </article>
          ))}
          {fleet.alerts.data && fleet.alerts.data.length > 0 && !fleet.attention.length ? (
            <p>{t("pages.noOpenAlertsInTheLoadedCohortThisDoesNot")}</p>
          ) : null}
        </section>
        <section className="panel">
          <h2>{t("pages.latestSignals")}</h2>
          <p>{t("pages.firstSixRegisteredDevicesFreshMeansAReadingWithinFive")}</p>
          <SectionFeedback
            resource={fleet.signals}
            label={t("pages.signals")}
            onRetry={() =>
              void (fleet.inventory.data ? fleet.reloadSignals() : fleet.reloadInventory())
            }
            emptyMessage={t("pages.noDevicesToCheckRegisterADeviceFirst")}
          />
          <SectionFeedback
            resource={fleet.locations}
            label={t("pages.locations")}
            onRetry={() => void fleet.reloadLocations()}
          />
          <div className="dashboard-signal-list">
            {fleet.signals.data?.map(({ device, telemetry, error }) => (
              <Link className="dashboard-signal-row" to={`/devices/${device.id}`} key={device.id}>
                <div>
                  <strong>{device.name}</strong>
                  <span>
                    {device.locationId
                      ? (locationById.get(device.locationId) ?? t("pages.locationUnavailable"))
                      : t("features.noLocation")}
                  </span>
                  <small>
                    <Trans
                      i18nKey="pages.registered2"
                      values={{ value0: codeLabel(device.status) }}
                    />
                  </small>
                </div>
                <div className="dashboard-signal-values">
                  {error ? (
                    <span>
                      <Trans i18nKey="pages.telemetryRefreshFailed2" values={{ value0: error }} />
                    </span>
                  ) : null}
                  {telemetry ? (
                    <>
                      <span>
                        {error
                          ? t("pages.retainedStaleSignal")
                          : isFreshSignal(telemetry)
                            ? t("pages.freshSignal")
                            : t("pages.staleSignal")}
                      </span>
                      <TimeDisplay value={telemetry.timestamp} />
                      <span>
                        {Object.entries(telemetry.readings)
                          .slice(0, 3)
                          .map(
                            ([name, value]) =>
                              `${name}: ${value.toLocaleString(i18n.resolvedLanguage)}`,
                          )
                          .join(" / ") || t("devices.noReadings")}
                      </span>
                    </>
                  ) : (
                    t("pages.noTelemetryEvidence")
                  )}
                </div>
              </Link>
            ))}
          </div>
        </section>
      </section>
    </>
  );
}

function MetricCard({
  label,
  value,
  stale,
}: {
  label: string;
  value: number | undefined;
  stale: boolean;
}) {
  const { t } = useTranslation();
  return (
    <article className="metric-card">
      <span>{label}</span>
      <strong>
        {value === undefined
          ? t("aiAgent.unavailable")
          : value.toLocaleString(i18n.resolvedLanguage)}
      </strong>
      {stale ? <small>{t("pages.staleRefreshFailed")}</small> : null}
    </article>
  );
}
