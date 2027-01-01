import { DeviceStatusAction, DeviceStatus } from "../devicesApi";
import { ResourceStatus } from "../../components/useSectionResource";
import { formatShortTime } from "../../shared/shortTime";
import { isOneOf } from "../../shared/valueMembership";
import { AnalyticsJobStatus } from "../../analytics/analyticsApi";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { DeviceDeletionAction } from "./DeviceDeletionAction";
import { formatEnum } from "./deviceDetailsFormatting";
import { useDeviceDetailsData } from "./useDeviceDetailsData";
import { useDeviceAnalyticsWorkspace } from "./useDeviceAnalyticsWorkspace";
import { useDeviceTelemetryWorkspace } from "./useDeviceTelemetryWorkspace";
import { useDeviceMaintenanceActions } from "./useDeviceMaintenanceActions";

export function DeviceDetailsHeader({
  details,
  telemetry,
  analytics,
  maintenance,
  isRegistryBusy,
  onRefresh,
}: {
  details: ReturnType<typeof useDeviceDetailsData>;
  telemetry: ReturnType<typeof useDeviceTelemetryWorkspace>;
  analytics: ReturnType<typeof useDeviceAnalyticsWorkspace>;
  maintenance: ReturnType<typeof useDeviceMaintenanceActions>;
  isRegistryBusy: boolean;
  onRefresh: () => Promise<void>;
}) {
  const { t } = useTranslation();
  const { device, locationName, isLoading, changeDeviceStatus } = details;
  const { latest } = telemetry;
  const { analyticsJob, isRecalculating, recalculateDeviceAnalytics } = analytics;
  const { suppressingMaintenanceWindow, upcomingMaintenanceWindows } = maintenance;
  const lastTelemetry = latest
    ? formatShortTime(latest.timestamp)
    : telemetry.latestResource.status === ResourceStatus.ERROR ||
        telemetry.latestResource.status === ResourceStatus.NO_ACCESS
      ? t("aiAgent.unavailable")
      : telemetry.latestResource.status === ResourceStatus.EMPTY
        ? t("devices.noSampleConfirmed")
        : t("devices.notConfirmed");
  const statusActions: { action: DeviceStatusAction; label: string }[] = [];
  if (device?.status === DeviceStatus.DISABLED)
    statusActions.push({ action: DeviceStatusAction.ENABLE, label: t("devices.enable") });
  if (
    device &&
    device.status !== DeviceStatus.DISABLED &&
    device.status !== DeviceStatus.DECOMMISSIONED
  )
    statusActions.push({ action: DeviceStatusAction.DISABLE, label: t("devices.disable") });
  if (device && device.status !== DeviceStatus.DECOMMISSIONED)
    statusActions.push({
      action: DeviceStatusAction.DECOMMISSION,
      label: t("devices.decommission"),
    });
  const calculationPending = Boolean(
    analyticsJob &&
    isOneOf(analyticsJob.status, [AnalyticsJobStatus.PENDING, AnalyticsJobStatus.RUNNING]),
  );
  return (
    <header className="page-header page-header-row">
      <div>
        <Link className="back-link" to="/devices">
          {t("app.devices2")}
        </Link>
        <h1>{device?.name ?? t("devices.deviceDetails")}</h1>
        <p>
          {device
            ? t("devices.valueValueLastTelemetryValue", {
                value0: locationName,
                value1: formatEnum(device.status),
                value2: lastTelemetry,
              })
            : details.resource.status === ResourceStatus.ERROR
              ? t("devices.deviceUnavailable")
              : t("devices.loadingDeviceStatus")}
        </p>
      </div>
      <div className="header-actions">
        {device ? (
          <DeviceDeletionAction
            deviceId={device.id}
            name={device.name}
            disabled={isRegistryBusy || details.statusBusy}
          />
        ) : null}
        {suppressingMaintenanceWindow ? (
          <span className="status-pill status-pill-maintenance">
            {t("devices.maintenanceActive")}
          </span>
        ) : upcomingMaintenanceWindows.length > 0 ? (
          <span className="status-pill status-pill-pending">
            <Trans
              i18nKey="devices.scheduled2"
              values={{ value0: upcomingMaintenanceWindows.length }}
            />
          </span>
        ) : null}
        <button
          className="ghost-button"
          type="button"
          onClick={() => void onRefresh()}
          disabled={isLoading}
        >
          {t("devices.refreshDevice")}
        </button>
        {statusActions.map(({ action, label }) => (
          <button
            key={action}
            className="ghost-button"
            type="button"
            onClick={() => void changeDeviceStatus(action)}
            disabled={isRegistryBusy || details.statusBusy}
          >
            {label}
          </button>
        ))}
        <button
          className="primary-button"
          type="button"
          onClick={() => void recalculateDeviceAnalytics()}
          disabled={isRecalculating || isLoading || calculationPending}
        >
          {isRecalculating ? t("devices.recalculating") : t("devices.recalculateRisk")}
        </button>
        {calculationPending ? (
          <button
            className="ghost-button"
            type="button"
            onClick={() => void analytics.refreshAnalyticsJob()}
          >
            {t("devices.checkCalculationStatus")}
          </button>
        ) : null}
        {analyticsJob ? (
          <span className={`status-pill status-pill-${analyticsJob.status.toLowerCase()}`}>
            <Trans i18nKey="devices.job2" values={{ value0: formatEnum(analyticsJob.status) }} />
          </span>
        ) : null}
      </div>
    </header>
  );
}
