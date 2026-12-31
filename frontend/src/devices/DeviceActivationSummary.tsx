import { ResourceStatus, useSectionResource } from "../components/useSectionResource";
import { DataSourceType, DataSourceProtocol } from "./deviceContract";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { HttpStatus } from "../api/httpStatus";
import { Trans, useTranslation } from "react-i18next";
import { useRef, useState, useEffectEvent } from "react";
import { Link } from "react-router-dom";
import { ApiError } from "../api/client";
import { SectionFeedback } from "../components/SectionFeedback";
import { getLatestTelemetry, type LatestTelemetry } from "../telemetry/telemetryApi";
import { getSimulationStatus, type SimulationRun } from "../simulation/simulationApi";
import type { DataSource, Device } from "./devicesApi";

export function activationRoute(deviceId: string, sourceId: string) {
  return `/devices/${deviceId}?tab=overview&setup=activation&dataSourceId=${encodeURIComponent(sourceId)}`;
}
export function DeviceActivationSummary({
  device,
  source,
  run,
}: {
  device: Device;
  source: DataSource;
  run?: SimulationRun;
}) {
  const { t } = useTranslation();
  const scope = `${device.id}:${source.id}`;
  const telemetry = useSectionResource<LatestTelemetry | null>(scope);
  const simulator = useSectionResource<SimulationRun>(scope);
  const simulatorSource = source.sourceType === DataSourceType.SIMULATOR;
  const [stopped, setStopped] = useState(false);
  const observed =
    telemetry.data &&
    Number.isFinite(Date.parse(telemetry.data.timestamp)) &&
    Object.keys(telemetry.data.readings ?? {}).length > 0;
  const measured = useRef(false);
  measured.current = Boolean(observed);
  const reading = useRef(false);
  const request = useRef<AbortController | null>(null);
  async function refresh() {
    if (reading.current) return;
    reading.current = true;
    const controller = new AbortController();
    request.current = controller;
    const timeout = window.setTimeout(() => controller.abort(), 10_000);
    try {
      await Promise.allSettled([
        telemetry.load(
          async () => {
            try {
              return await getLatestTelemetry(device.id, controller.signal);
            } catch (error) {
              if (error instanceof ApiError && error.status === HttpStatus.NOT_FOUND) return null;
              throw error;
            }
          },
          (data) => !data || !Object.keys(data.readings ?? {}).length,
        ),
        ...(simulatorSource
          ? [simulator.load(() => getSimulationStatus(device.id, controller.signal))]
          : []),
      ]);
    } finally {
      window.clearTimeout(timeout);
      reading.current = false;
    }
  }
  const adoptKnownRun = useEffectEvent(() => {
    if (run) simulator.setData(run);
  });
  const readMeasurements = useEffectEvent(refresh);
  useTriggeredEffect([scope], [], () => {
    measured.current = false;
    setStopped(false);
    adoptKnownRun();
    void readMeasurements();
    const started = Date.now();
    const interval = window.setInterval(() => {
      if (Date.now() - started >= 60_000) {
        setStopped(true);
        window.clearInterval(interval);
        return;
      }
      if (!document.hidden && !measured.current) void readMeasurements();
    }, 5_000);
    return () => {
      window.clearInterval(interval);
      request.current?.abort();
    };
  });
  const base = new URL(import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080");
  base.username = "";
  base.password = "";
  base.search = "";
  base.hash = "";
  const endpoint = `${base.toString().replace(/\/$/, "")}/ingestion/readings`;
  const sample = JSON.stringify(
    {
      ...(source.protocol === DataSourceProtocol.MQTT
        ? {}
        : { deviceId: device.id, sourceId: source.externalId }),
      timestamp: "<ISO-8601 UTC timestamp>",
      metrics: { activePowerW: 120 },
    },
    null,
    2,
  );
  return (
    <section className="panel device-activation-summary">
      <h2>
        <Trans i18nKey="devices.connect2" values={{ value0: device.name }} />
      </h2>
      <p>
        <Trans
          i18nKey="devices.registeredSourceConfiguredRegistrationDoesNotEstablishConnectivity"
          values={{ value0: device.status, value1: source.externalId, value2: source.protocol }}
        />
      </p>
      <p role="status">
        {observed
          ? t("devices.deviceMeasurementObservedValue", { value0: telemetry.data?.timestamp })
          : telemetry.status === ResourceStatus.NO_ACCESS
            ? t("devices.measurementAccessUnavailable")
            : t("devices.awaitingFirstConfirmedMeasurement")}
      </p>
      <p className="muted-text">
        {t("devices.latestTelemetryIsDeviceScopedThisEndpointCannotProveWhich")}
      </p>
      <SectionFeedback
        resource={telemetry}
        label={t("devices.firstMeasurement")}
        emptyMessage={t("devices.noMeasurementConfirmedConnectTheSenderThenRefreshMeasurements")}
        onRetry={() => void refresh()}
      />
      <button
        type="button"
        className="ghost-button"
        disabled={telemetry.refreshing}
        onClick={() => void refresh()}
      >
        {t("devices.refreshMeasurements")}
      </button>
      {stopped && !observed ? (
        <p>{t("devices.automaticChecksPausedAfterOneMinuteRefreshToCheckAgain")}</p>
      ) : null}
      {simulatorSource ? (
        <>
          <p>
            <Trans
              i18nKey="devices.simulatorGeneratedPoints"
              values={{
                value0:
                  simulator.status === ResourceStatus.NO_ACCESS
                    ? t("devices.accessUnavailable")
                    : (simulator.data?.status ?? run?.status ?? t("devices.statusNotConfirmed")),
                value1: simulator.data?.runId ? ` · ${simulator.data.runId}` : "",
                value2: simulator.data?.generatedPoints ?? t("devices.unknown"),
              }}
            />
          </p>
          <SectionFeedback
            resource={simulator}
            label={t("devices.simulatorStatus")}
            onRetry={() => void refresh()}
          />
          <Link to={`/devices/${device.id}?tab=simulation`}>
            {t("devices.openSimulatorControls")}
          </Link>
        </>
      ) : (
        <>
          <h3>
            {source.protocol === DataSourceProtocol.MQTT
              ? t("devices.mqttSender")
              : t("devices.apiSender")}
          </h3>
          {source.protocol === DataSourceProtocol.MQTT ? (
            <>
              <p>
                {t("devices.useTheAdministratorProvidedBrokerAndMqttAuthorizationSettingsBroker")}
              </p>
              <code>
                {t("devices.voltcanarySources")}
                {source.externalId}
                {t("devices.telemetry2")}
              </code>
            </>
          ) : (
            <>
              <p>
                <Trans
                  i18nKey="devices.post2"
                  values={{ value0: endpoint }}
                  components={{ part0: <code /> }}
                />
              </p>
              <p>
                <Trans
                  i18nKey="devices.headerAuthorizationBearerUseTheSourceCredentialAfterReviewing"
                  components={{ part0: <code /> }}
                />
              </p>
            </>
          )}
          <pre>{sample}</pre>
        </>
      )}
      <p>{t("devices.issuingOrRotatingASourceCredentialGrantsTelemetryIngestionTo")}</p>
      <div className="action-row">
        <Link className="ghost-button button-link" to={`/devices/${device.id}?tab=configuration`}>
          {t("devices.reviewSourceCredentialAction")}
        </Link>
        <Link className="ghost-button button-link" to={activationRoute(device.id, source.id)}>
          {t("devices.openActivationContinuation")}
        </Link>
      </div>
    </section>
  );
}
