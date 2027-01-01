import { BuiltInDeviceType } from "../devices/deviceContract";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { useTranslation } from "react-i18next";
import { DeviceDetailsHeader } from "../devices/details/DeviceDetailsHeader";
import { DeviceAnalyticsPanel } from "../devices/details/DeviceAnalyticsPanel";
import { DeviceTelemetryPanel } from "../devices/details/DeviceTelemetryPanel";
import { useDeviceInsights } from "../devices/details/useDeviceInsights";
import { listLocations as detailsLoadLocations } from "../devices/devicesApi";
import { useTaskEvidence } from "../aiAgent/taskEvidence";
import { DeviceAlertsPanel } from "../devices/details/DeviceAlertsPanel";
import { normalizeDeviceTab } from "../devices/details/deviceInsightPresentation";
import { DeviceConfigurationPanel } from "../devices/details/DeviceConfigurationPanel";
import { VehicleMovementPanel } from "../vehicles/VehicleMovementPanel";
import { DeviceSimulationPanel } from "../devices/details/DeviceSimulationPanel";
import { DeviceMaintenancePanel } from "../devices/details/DeviceMaintenancePanel";
import { useState, useEffectEvent } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";

import { DeviceDetailsTab, DeviceTabs } from "../devices/details/DeviceTabs";
import { formatShortDateTime } from "../devices/details/deviceDetailsFormatting";
import { useDeviceAlertsWorkspace } from "../devices/details/useDeviceAlertsWorkspace";
import { useDeviceAnalyticsWorkspace } from "../devices/details/useDeviceAnalyticsWorkspace";
import { useDeviceDetailsData } from "../devices/details/useDeviceDetailsData";
import { useDeviceMaintenanceActions } from "../devices/details/useDeviceMaintenanceActions";
import { useDeviceRegistryActions } from "../devices/details/useDeviceRegistryActions";
import { useDeviceSimulationWorkspace } from "../devices/details/useDeviceSimulationWorkspace";
import { useDeviceTelemetryWorkspace } from "../devices/details/useDeviceTelemetryWorkspace";
import { SectionFeedback } from "../components/SectionFeedback";

import { DeviceActivationSummary } from "../devices/DeviceActivationSummary";
import { DeviceOverview } from "../devices/details/DeviceOverview";

export function DeviceDetailsPage() {
  useTranslation();
  const { deviceId } = useParams();
  return <DeviceDetailsWorkspace key={deviceId} deviceId={deviceId} />;
}

function DeviceDetailsWorkspace({ deviceId }: { deviceId?: string }) {
  const { t } = useTranslation();
  const [searchParams, setSearchParams] = useSearchParams();
  const activeTab = normalizeDeviceTab(searchParams.get("tab"));
  const [isChecked, setIsChecked] = useState(false);
  const [simulationSourceToken, setSimulationSourceToken] = useState<string | null>(null);
  const details = useDeviceDetailsData(deviceId);
  const telemetry = useDeviceTelemetryWorkspace({ deviceId, activeTab, searchParams });
  const analytics = useDeviceAnalyticsWorkspace(deviceId);
  const maintenance = useDeviceMaintenanceActions(deviceId);
  const alerts = useDeviceAlertsWorkspace(deviceId);
  const simulation = useDeviceSimulationWorkspace({
    deviceId,
    activeTab,
    onSourceTokenGenerated: setSimulationSourceToken,
  });
  const registry = useDeviceRegistryActions({
    deviceId,
    onSourceTokenRotated: simulation.syncSourceToken,
  });

  const { device, locationName, isLoading, setIsLoading, loadDeviceContext } = details;
  useTaskEvidence({
    names: { device: device?.name, location: locationName ?? undefined },
    interval: { from: searchParams.get("from"), to: searchParams.get("to") },
  });
  const { latest, loadTelemetry } = telemetry;
  const { risk, loadAnalytics } = analytics;
  const { maintenanceWindows, suppressingMaintenanceWindow, refreshMaintenanceWindows } =
    maintenance;
  const { loadDeviceAlerts } = alerts;
  const { loadSimulation } = simulation;
  const { loadRegistry } = registry;

  const error = details.actionError ?? analytics.error ?? alerts.error ?? registry.error;

  async function load() {
    if (!deviceId) {
      return;
    }
    setIsLoading(true);
    details.setError(null);
    analytics.setError(null);
    alerts.setError(null);
    registry.setError(null);
    try {
      const results = await Promise.allSettled([
        loadDeviceContext(deviceId),
        refreshMaintenanceWindows(deviceId),
        loadDeviceAlerts(deviceId),
        loadTelemetry(deviceId),
        loadAnalytics(deviceId),
        loadRegistry(deviceId),
        loadSimulation(deviceId),
      ]);
      const failure = results.find((result) => result.status === "rejected");
      if (failure?.status === "rejected") throw failure.reason;
    } catch (requestError) {
      details.setError(
        requestError instanceof Error ? requestError.message : t("pages.failedToLoadDevice"),
      );
    } finally {
      setIsLoading(false);
    }
  }

  const loadDevice = useEffectEvent(load);
  useTriggeredEffect([deviceId], [], () => void loadDevice());
  const insights = useDeviceInsights(deviceId, telemetry, analytics);

  function changeTab(tab: DeviceDetailsTab) {
    setSearchParams(tab === DeviceDetailsTab.OVERVIEW ? {} : { tab });
  }

  return (
    <>
      {details.confirmationDialog}
      <DeviceDetailsHeader
        details={details}
        telemetry={telemetry}
        analytics={analytics}
        maintenance={maintenance}
        isRegistryBusy={registry.isRegistryBusy}
        onRefresh={load}
      />

      <SectionFeedback
        resource={details.resource}
        label={t("maintenance.device")}
        onRetry={() => void loadDeviceContext()}
      />
      <SectionFeedback
        resource={details.locationResource}
        label={t("pages.locations")}
        onRetry={() => void details.locationResource.load(detailsLoadLocations)}
      />
      {error ? <div className="error-message">{error}</div> : null}
      {alerts.confirmationDialog}
      {activeTab === DeviceDetailsTab.ALERTS ? (
        <SectionFeedback
          resource={alerts.resource}
          label={t("pages.deviceAlerts")}
          onRetry={() => void loadDeviceAlerts()}
        />
      ) : null}
      {activeTab === DeviceDetailsTab.OVERVIEW ||
      activeTab === DeviceDetailsTab.TELEMETRY ||
      activeTab === DeviceDetailsTab.ANALYTICS ? (
        <SectionFeedback
          resource={telemetry.resource}
          label={t("devices.telemetry3")}
          onRetry={() => void loadTelemetry()}
          emptyMessage={t("pages.noSamplesInThisRangeWidenTheIntervalOr")}
        />
      ) : null}
      {telemetry.telemetryFailures.length ? (
        <div className="warning-message">
          {t("pages.someMetricsAreUnavailable")} {telemetry.telemetryFailures.join("; ")}
        </div>
      ) : null}
      {activeTab === DeviceDetailsTab.ANALYTICS
        ? analytics.sections.map(({ label, resource }) => (
            <SectionFeedback
              key={label}
              resource={resource}
              label={label}
              onRetry={() => void loadAnalytics()}
            />
          ))
        : null}
      {isLoading ? <section className="panel">{t("pages.loadingDevice")}</section> : null}

      {!isLoading && device ? (
        <>
          <DeviceTabs
            vehicle={device?.type === BuiltInDeviceType.VEHICLE}
            activeTab={activeTab}
            onChange={changeTab}
          >
            {suppressingMaintenanceWindow &&
            (activeTab === DeviceDetailsTab.TELEMETRY ||
              activeTab === DeviceDetailsTab.ANALYTICS ||
              activeTab === DeviceDetailsTab.ALERTS) ? (
              <section className="maintenance-notice">
                <div>
                  <strong>{suppressingMaintenanceWindow.title}</strong>
                  <span>
                    {formatShortDateTime(suppressingMaintenanceWindow.startAt)} -{" "}
                    {formatShortDateTime(suppressingMaintenanceWindow.endAt)}
                  </span>
                </div>
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => changeTab(DeviceDetailsTab.MAINTENANCE)}
                >
                  {t("pages.openMaintenance")}
                </button>
              </section>
            ) : null}

            {activeTab === DeviceDetailsTab.MAINTENANCE ? (
              <DeviceMaintenancePanel workspace={maintenance} />
            ) : null}
            {activeTab === DeviceDetailsTab.SIMULATION ? (
              <DeviceSimulationPanel simulation={simulation} />
            ) : null}

            {activeTab === DeviceDetailsTab.CONFIGURATION ? (
              <DeviceConfigurationPanel registry={registry} sourceToken={simulationSourceToken} />
            ) : null}

            {activeTab === DeviceDetailsTab.OVERVIEW && searchParams.get("setup") === "activation"
              ? (() => {
                  const source = registry.dataSources.find(
                    (item) =>
                      item.id === searchParams.get("dataSourceId") && item.deviceId === device.id,
                  );
                  return source ? (
                    <DeviceActivationSummary device={device} source={source} />
                  ) : (
                    <section className="panel">
                      <p>
                        {t("pages.activationSourceIsUnavailableOrLoadingReviewTheRegisteredSource")}
                      </p>
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => void loadRegistry(device.id)}
                      >
                        {t("pages.retrySourceRead")}
                      </button>
                      <Link to={`/devices/${device.id}?tab=configuration`}>
                        {t("pages.openSourceConfiguration")}
                      </Link>
                    </section>
                  );
                })()
              : null}
            {activeTab === DeviceDetailsTab.OVERVIEW ? (
              <DeviceOverview device={device} latest={latest} risk={risk} />
            ) : null}

            {activeTab === DeviceDetailsTab.TELEMETRY ? (
              <DeviceTelemetryPanel deviceId={deviceId} telemetry={telemetry} insights={insights} />
            ) : null}
            {activeTab === DeviceDetailsTab.ANALYTICS ? (
              <DeviceAnalyticsPanel
                telemetry={telemetry}
                insights={insights}
                analytics={analytics}
                maintenanceWindows={maintenanceWindows}
                isChecked={isChecked}
                onCheck={() => setIsChecked(true)}
              />
            ) : null}

            {activeTab === DeviceDetailsTab.ALERTS ? <DeviceAlertsPanel alerts={alerts} /> : null}
            {activeTab === DeviceDetailsTab.MOVEMENT &&
            device?.type === BuiltInDeviceType.VEHICLE &&
            deviceId ? (
              <VehicleMovementPanel deviceId={deviceId} />
            ) : null}
          </DeviceTabs>
        </>
      ) : null}
    </>
  );
}
