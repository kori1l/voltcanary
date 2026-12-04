import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleCurrentSpeed } from "./VehicleCurrentSpeed";
import { TransportDetails } from "./TransportDetails";
import { useEffect, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { openAssistant } from "../aiAgent/assistantWindowState";
import { SidebarToggle } from "../components/NavigationVisibility";
import { listDataSources, type Device, type DataSource } from "../devices/devicesApi";
import { discoverFleet } from "./fleetDiscovery";
import { fleetPositions, readMonitoring, type VehicleTarget } from "./monitoringApi";
import {
  defaultMonitoring,
  movementState,
  type MonitoringSettings,
  MovementState,
} from "./monitoringModel";
import type { LatestPosition, PositionEvidence } from "./positionApi";
import { FleetMap } from "./FleetMap";
import { VehicleHistory } from "./VehicleHistory";
import { VehicleZones } from "./VehicleZones";
import "./vehicle.css";

interface FleetDevice {
  device: Device;
  sources: DataSource[];
  sourceId: string;
}
export function VehicleConsole() {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const [dirty, setDirty] = useState(false);
  const [acceptedReview, setAcceptedReview] = useState<string | undefined>(
    params.get("reviewId") ?? undefined,
  );
  useEffect(() => {
    if (!dirty) setAcceptedReview(params.get("reviewId") ?? undefined);
  }, [dirty, params.get("reviewId")]);
  const requestedDevice = params.get("deviceId"),
    requestedSource = params.get("dataSourceId");
  const canLeave = () =>
    !dirty ||
    window.confirm(t("vehicles.discardUnsavedMonitoringChangesBeforeChangingVehicleSourceOr"));
  function selectVehicle(id: string) {
    if (!canLeave()) return;
    setDirty(false);
    setSelected(id);
    setParams(
      (previous) => {
        const next = new URLSearchParams(previous);
        next.set("deviceId", id);
        next.delete("dataSourceId");
        next.delete("reviewId");
        next.delete("latitude");
        next.delete("longitude");
        return next;
      },
      { replace: true },
    );
  }
  function sectionChange(value: string) {
    if (!canLeave()) return;
    setDirty(false);
    setSection(value);
    setParams(
      (previous) => {
        const next = new URLSearchParams(previous);
        next.set("section", value);
        next.delete("reviewId");
        return next;
      },
      { replace: true },
    );
  }

  const [devices, setDevices] = useState<FleetDevice[]>([]),
    [positions, setPositions] = useState<LatestPosition[]>([]),
    [selected, setSelected] = useState(requestedDevice ?? ""),
    [search, setSearch] = useState(""),
    [filter, setFilter] = useState<MovementState | "ALL">("ALL"),
    [section, setSection] = useState(
      ["LIVE", "HISTORY", "ZONES"].includes(params.get("section") ?? "")
        ? params.get("section")!
        : "LIVE",
    );
  const [error, setError] = useState<string | null>(null),
    [discoveryError, setDiscoveryError] = useState<string | null>(null),
    [loading, setLoading] = useState(true),
    [reload, setReload] = useState(0),
    [capped, setCapped] = useState(false);
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    setDiscoveryError(null);
    setDevices([]);
    setPositions([]);
    void discoverFleet(controller.signal)
      .then(async ({ items, capped }) => {
        const found = await Promise.all(
          items.map(async (device) => {
            const sources = (await listDataSources(device.id)).filter(
              (source) => source.protocol === "REST",
            );
            return {
              device,
              sources,
              sourceId:
                device.id === requestedDevice && requestedSource
                  ? (sources.find((source) => source.id === requestedSource)?.externalId ?? "")
                  : sources.length === 1
                    ? sources[0].externalId
                    : "",
            };
          }),
        );
        if (active) {
          setCapped(capped);
          setDevices(found);
          setSelected((id) =>
            requestedDevice
              ? found.some((item) => item.device.id === requestedDevice)
                ? requestedDevice
                : ""
              : found.some((item) => item.device.id === id)
                ? id
                : (found[0]?.device.id ?? ""),
          );
        }
      })
      .catch((err) => {
        if (active)
          setDiscoveryError(
            err instanceof Error ? err.message : t("vehicles.vehicleDiscoveryFailed"),
          );
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      controller.abort();
    };
  }, [reload]);
  const targets = useMemo(
    () =>
      devices
        .filter((item) => item.sourceId)
        .map((item) => ({ deviceId: item.device.id, sourceId: item.sourceId })),
    [devices],
  );
  useEffect(() => {
    setPositions([]);
    setError(null);
  }, [targets]);
  useEffect(() => {
    if (!targets.length) return;
    let active = true,
      inFlight = false;
    let controller: AbortController | undefined;
    async function refresh() {
      if (inFlight || !active || document.hidden || section !== "LIVE") return;
      inFlight = true;
      controller = new AbortController();
      try {
        const result = await fleetPositions(targets, controller.signal);
        if (active) {
          setPositions(result);
          setError(null);
        }
      } catch (err) {
        if (active && !controller.signal.aborted)
          setError(err instanceof Error ? err.message : t("vehicles.fleetRefreshFailed"));
      } finally {
        inFlight = false;
      }
    }
    void refresh();
    const timer = setInterval(() => void refresh(), 5000),
      visibility = () => {
        if (document.hidden) controller?.abort();
        else void refresh();
      };
    document.addEventListener("visibilitychange", visibility);
    return () => {
      active = false;
      controller?.abort();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [targets, section]);
  useEffect(() => {
    if (!requestedDevice || !devices.length) return;
    const item = devices.find((item) => item.device.id === requestedDevice);
    if (!item) {
      setError(t("vehicles.selectedVehicleIsUnavailableChooseAnAuthorizedVehicleFrom"));
      return;
    }
    const nextSection = params.get("section"),
      nextSource = requestedSource
        ? (item.sources.find((source) => source.id === requestedSource)?.externalId ?? "")
        : item.sourceId;
    if (
      dirty &&
      (requestedDevice !== selected ||
        nextSource !== item.sourceId ||
        (nextSection && nextSection !== section))
    ) {
      setError(t("vehicles.unsavedMonitoringChangesRetainedSaveOrReloadBeforeSwitching"));
      return;
    }
    if (requestedDevice !== selected) setSelected(requestedDevice);
    if (
      nextSection &&
      ["LIVE", "HISTORY", "ZONES"].includes(nextSection) &&
      nextSection !== section
    )
      setSection(nextSection);
    if (nextSource !== item.sourceId)
      setDevices((values) =>
        values.map((value) =>
          value.device.id === requestedDevice ? { ...value, sourceId: nextSource } : value,
        ),
      );
  }, [requestedDevice, requestedSource, params.get("section"), selected, devices, dirty, section]);
  const current = devices.find((item) => item.device.id === selected),
    latest = positions.find(
      (item) => item.deviceId === selected && item.sourceId === current?.sourceId,
    );
  const [settings, setSettings] = useState<MonitoringSettings>(defaultMonitoring),
    [settingsError, setSettingsError] = useState<string | null>(null),
    [settingsLoading, setSettingsLoading] = useState(false);
  useEffect(() => {
    setSettings(defaultMonitoring);
    setSettingsError(null);
    if (!selected) return;
    const controller = new AbortController();
    setSettingsLoading(true);
    void readMonitoring(selected, controller.signal)
      .then(setSettings)
      .catch((err) => {
        if (!controller.signal.aborted)
          setSettingsError(err instanceof Error ? err.message : t("vehicles.settingsUnavailable"));
      })
      .finally(() => {
        if (!controller.signal.aborted) setSettingsLoading(false);
      });
    return () => controller.abort();
  }, [selected]);
  const visible = devices.filter(
    (item) =>
      item.device.name.toLowerCase().includes(search.toLowerCase()) &&
      (filter === "ALL" ||
        movementState(
          positions.find(
            (point) => point.deviceId === item.device.id && point.sourceId === item.sourceId,
          ),
        ) === filter),
  );
  const markers = visible.flatMap((item) => {
    const latest = positions.find(
      (point) => point.deviceId === item.device.id && point.sourceId === item.sourceId,
    );
    return latest ? [{ deviceId: item.device.id, name: item.device.name, latest }] : [];
  });
  const target: VehicleTarget | undefined = current?.sourceId
    ? { deviceId: current.device.id, sourceId: current.sourceId }
    : undefined;
  const evidence: PositionEvidence | null = latest
    ? {
        latest,
        history: {
          ...latest,
          from: latest.asOf,
          to: latest.asOf,
          points: latest.position ? [latest.position] : [],
          returnedCount: latest.position ? 1 : 0,
          truncated: false,
        },
      }
    : null;
  return (
    <main className="vehicle-console">
      <header className="vehicle-console-header">
        <div className="vehicle-console-heading">
          <SidebarToggle />
          <h1>{t("app.vehicles2")}</h1>
        </div>
        <div className="action-row">
          <Link className="primary-button" to="/devices">
            {t("vehicles.addVehicle")}
          </Link>
          <button
            type="button"
            className="ghost-button"
            onClick={() => setReload((value) => value + 1)}
          >
            {t("vehicles.reloadFleet")}
          </button>
        </div>
      </header>
      {loading ? <p role="status">{t("vehicles.loadingVehiclesAndSources")}</p> : null}
      {discoveryError ? <p role="alert">{discoveryError}</p> : null}
      {error ? (
        <p role="alert">
          <Trans
            i18nKey="vehicles.lastFleetSnapshotRetainedLiveRefreshUnavailable2"
            values={{ value0: error }}
          />
        </p>
      ) : null}
      {capped ? <p>{t("vehicles.first100VehiclesShown")}</p> : null}
      {section !== "LIVE" ? (
        <p role="status">
          {t("vehicles.liveFleetRefreshPausedWhileViewingHistoryOrEditingSettings")}
        </p>
      ) : null}
      <div className="vehicle-fleet-layout">
        <aside className="vehicle-fleet-sidebar" aria-label={t("vehicles.vehicleFiltersAndList")}>
          <div className="vehicle-fleet-filters">
            <label>
              {t("vehicles.searchVehicles")}{" "}
              <input
                type="search"
                placeholder={t("vehicles.nameOrVehicleId")}
                value={search}
                onChange={(event) => setSearch(event.target.value)}
              />
            </label>
            <label>
              {t("vehicles.movementStatus")}{" "}
              <select
                value={filter}
                onChange={(event) => setFilter(event.target.value as MovementState | "ALL")}
              >
                {[
                  "ALL",
                  MovementState.MOVING,
                  MovementState.PARKED,
                  MovementState.STALE,
                  MovementState.NO_DATA,
                  MovementState.UNKNOWN,
                ].map((state) => (
                  <option key={state}>{state}</option>
                ))}
              </select>
            </label>
            <span className="vehicle-fleet-count">
              <Trans
                i18nKey="vehicles.vehicles5sVisibleLiveRefresh2"
                values={{ value0: devices.length }}
              />
            </span>
          </div>
          <div className="vehicle-fleet-list">
            {visible.map((item) => {
              const point = positions.find(
                (point) => point.deviceId === item.device.id && point.sourceId === item.sourceId,
              );
              return (
                <article
                  key={item.device.id}
                  className={selected === item.device.id ? "selected" : ""}
                >
                  <button
                    type="button"
                    className="vehicle-fleet-select"
                    aria-label={item.device.name}
                    aria-pressed={selected === item.device.id}
                    onClick={() => selectVehicle(item.device.id)}
                  >
                    <span className="vehicle-fleet-item-heading">
                      <strong>{item.device.name}</strong>
                      <span className="vehicle-fleet-status">{movementState(point)}</span>
                    </span>
                    {point?.position ? (
                      <small>
                        <VehicleCurrentSpeed
                          latest={point}
                          unavailable={Boolean(error) || section !== "LIVE"}
                        />
                        <time dateTime={point.position.recordedAt}>
                          {new Date(point.position.recordedAt).toLocaleString(
                            i18n.resolvedLanguage,
                          )}
                        </time>
                      </small>
                    ) : null}
                  </button>
                  {item.sources.length !== 1 ? (
                    <label>
                      {t("vehicles.gpsSource")}{" "}
                      <select
                        value={item.sourceId}
                        onChange={(event) => {
                          if (!canLeave()) return;
                          setDirty(false);
                          const source = item.sources.find(
                            (source) => source.externalId === event.target.value,
                          );
                          setDevices((values) =>
                            values.map((value) =>
                              value.device.id === item.device.id
                                ? { ...value, sourceId: event.target.value }
                                : value,
                            ),
                          );
                          setParams(
                            (previous) => {
                              const next = new URLSearchParams(previous);
                              next.set("deviceId", item.device.id);
                              next.delete("reviewId");
                              if (source) next.set("dataSourceId", source.id);
                              else next.delete("dataSourceId");
                              return next;
                            },
                            { replace: true },
                          );
                        }}
                      >
                        <option value="">{t("vehicles.selectSource")}</option>
                        {item.sources.map((source) => (
                          <option key={source.id} value={source.externalId}>
                            {source.externalId}
                          </option>
                        ))}
                      </select>
                    </label>
                  ) : null}
                </article>
              );
            })}
            {!loading && !discoveryError && !devices.length ? (
              <p>{t("vehicles.noVehiclesCreateAnAutomobileInDevicesAndConfigureIts")}</p>
            ) : null}
          </div>
        </aside>
        <FleetMap items={markers} selected={selected} onSelect={selectVehicle} />
      </div>
      {current ? (
        <section className="panel vehicle-console-detail">
          <header className="section-header">
            <h2>{current.device.name}</h2>
            <button
              type="button"
              className="ghost-button"
              onClick={() => {
                if (dirty) {
                  window.alert(t("vehicles.reviewOrDiscardUnsavedMonitoringChangesBeforeAskingAi"));
                  return;
                }
                setParams(
                  (previous) => {
                    const next = new URLSearchParams(previous);
                    next.set("deviceId", selected);
                    const source = current.sources.find(
                      (source) => source.externalId === current.sourceId,
                    );
                    if (source) next.set("dataSourceId", source.id);
                    else next.delete("dataSourceId");
                    return next;
                  },
                  { replace: true },
                );
                openAssistant();
              }}
            >
              {t("vehicles.aiMonitoring")}
            </button>
            {current.device.metadata?.feedProvider === "HSL" ? (
              <Link to={`/devices/${selected}?tab=movement`}>{t("vehicles.deviceSource")}</Link>
            ) : (
              <Link to={`/devices/${selected}?tab=simulation`}>
                {t("vehicles.configureEmulator")}
              </Link>
            )}
          </header>
          <div className="action-row vehicle-console-tabs">
            {["LIVE", "HISTORY", "ZONES"].map((value) => (
              <button
                type="button"
                key={value}
                className={section === value ? "primary-button" : "ghost-button"}
                onClick={() => sectionChange(value)}
              >
                {value === "HISTORY"
                  ? t("vehicles.tripsPlayback")
                  : value === "ZONES"
                    ? t("vehicles.zonesSettings")
                    : t("vehicles.liveMeasurements")}
              </button>
            ))}
          </div>
          {settingsError ? (
            <p role="alert">
              <Trans
                i18nKey="vehicles.monitoringDefaultsShownSavedSettingsNotLoaded2"
                values={{ value0: settingsError }}
              />
            </p>
          ) : null}
          {section === "LIVE" ? (
            <div className="vehicle-live-summary">
              <p>
                {latest?.position
                  ? `${latest.position.latitude.toFixed(5)}, ${latest.position.longitude.toFixed(5)}`
                  : t("vehicles.waitingForGpsObservations")}
              </p>
              <span>
                <Trans
                  i18nKey="vehicles.ignition2"
                  values={{
                    value0:
                      latest?.position?.ignition == null
                        ? t("devices.noData")
                        : latest.position.ignition === 1
                          ? t("vehicles.on")
                          : t("components.off"),
                  }}
                />
              </span>
              <span>
                <Trans
                  i18nKey="vehicles.fuel2"
                  values={{
                    value0:
                      latest?.position?.fuelPercent == null
                        ? t("devices.noData")
                        : `${latest.position.fuelPercent.toFixed(1)}%`,
                  }}
                />
              </span>
              <span>
                <Trans
                  i18nKey="vehicles.odometer2"
                  values={{
                    value0:
                      latest?.position?.odometerKm == null
                        ? t("devices.noData")
                        : `${latest.position.odometerKm.toFixed(2)} km`,
                  }}
                />
              </span>
              {current.device.metadata?.feedProvider === "HSL" ? (
                <p>{t("vehicles.realGpsObservationsHelsinkiSourceHslHfpOpenDataFuel")}</p>
              ) : (
                <p>{t("vehicles.vehicleValuesAreSimulatedWhenEnabledInDemoToolsOdometer")}</p>
              )}
            </div>
          ) : null}
          {section === "LIVE" ? <TransportDetails context={latest?.position?.transport} /> : null}
          {section === "HISTORY" && target ? (
            <VehicleHistory
              key={`${selected}:${target.sourceId}`}
              target={target}
              settings={settings}
            />
          ) : null}
          {section === "ZONES" && !settingsLoading && !settingsError ? (
            <VehicleZones
              key={`${selected}:${current.sourceId}`}
              reviewId={acceptedReview}
              onDirtyChange={setDirty}
              onAiPoint={(latitude, longitude) => {
                setParams(
                  (previous) => {
                    const next = new URLSearchParams(previous);
                    next.set("deviceId", selected);
                    next.set("latitude", String(latitude));
                    next.set("longitude", String(longitude));
                    const source = current.sources.find(
                      (source) => source.externalId === current.sourceId,
                    );
                    if (source) next.set("dataSourceId", source.id);
                    else next.delete("dataSourceId");
                    return next;
                  },
                  { replace: true },
                );
                openAssistant();
              }}
              onReviewChange={(id) =>
                setParams(
                  (previous) => {
                    const next = new URLSearchParams(previous);
                    if (id) next.set("reviewId", id);
                    else next.delete("reviewId");
                    return next;
                  },
                  { replace: true },
                )
              }
              deviceId={selected}
              settings={settings}
              onSave={setSettings}
              evidence={evidence}
            />
          ) : null}
          {!target ? <p>{t("vehicles.selectAGpsSourceForThisVehicle")}</p> : null}
        </section>
      ) : null}
    </main>
  );
}
