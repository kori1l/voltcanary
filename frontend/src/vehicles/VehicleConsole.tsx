import { DataSourceProtocol } from "../devices/deviceContract";
import {
  VehicleSection,
  VehicleFeedProvider,
  ALL_MOVEMENT_STATES,
  type MovementFilter,
} from "./vehicleContract";
import { t as translate } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleFleetList, type FleetDevice } from "./VehicleFleetList";
import { VehicleLiveSummary } from "./VehicleLiveSummary";
import { useFleetPositions } from "./useFleetPositions";
import { useMonitoringSettings } from "./useMonitoringSettings";
import { TransportDetails } from "./TransportDetails";
import { useEffect, useMemo, useState, useEffectEvent } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { openAssistant } from "../aiAgent/assistantWindowState";
import { SidebarToggle } from "../components/NavigationVisibility";
import { listDataSources, type Device, type DataSource } from "../devices/devicesApi";
import { discoverFleet } from "./fleetDiscovery";
import { type VehicleTarget } from "./monitoringApi";
import { movementState } from "./monitoringModel";
import type { PositionEvidence } from "./positionApi";
import { FleetMap } from "./FleetMap";
import { VehicleHistory } from "./VehicleHistory";
import { VehicleZones } from "./VehicleZones";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import "./vehicle.css";

const vehicleSection = (value: string | null) =>
  Object.values(VehicleSection).find((section) => section === value) ?? null;

export function VehicleConsole() {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const [dirty, setDirty] = useState(false);
  const [acceptedReview, setAcceptedReview] = useState<string | undefined>(
    params.get("reviewId") ?? undefined,
  );
  const requestedReview = params.get("reviewId") ?? undefined;
  useEffect(() => {
    if (!dirty) setAcceptedReview(requestedReview);
  }, [dirty, requestedReview]);
  const requestedDevice = params.get("deviceId"),
    requestedSource = params.get("dataSourceId"),
    requestedSection = vehicleSection(params.get("section"));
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
  function sectionChange(value: VehicleSection) {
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
    [selected, setSelected] = useState(requestedDevice ?? ""),
    [search, setSearch] = useState(""),
    [filter, setFilter] = useState<MovementFilter>(ALL_MOVEMENT_STATES),
    [section, setSection] = useState<VehicleSection>(requestedSection ?? VehicleSection.LIVE);
  const [discoveryError, setDiscoveryError] = useState<string | null>(null),
    [loading, setLoading] = useState(true),
    [reload, setReload] = useState(0),
    [capped, setCapped] = useState(false);
  const initialSource = useEffectEvent((device: Device, sources: DataSource[]) => {
    if (device.id === requestedDevice && requestedSource)
      return sources.find((source) => source.id === requestedSource)?.externalId ?? "";
    return sources.length === 1 ? sources[0].externalId : "";
  });
  const selectDiscovered = useEffectEvent((found: FleetDevice[]) =>
    setSelected((id) => {
      const isFound = (candidate: string) => found.some((item) => item.device.id === candidate);
      if (requestedDevice) return isFound(requestedDevice) ? requestedDevice : "";
      return isFound(id) ? id : (found[0]?.device.id ?? "");
    }),
  );
  useTriggeredEffect([reload], [], () => {
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    setDiscoveryError(null);
    setDevices([]);
    void discoverFleet(controller.signal)
      .then(async ({ items, capped }) => {
        const found = await Promise.all(
          items.map(async (device) => {
            const sources = (await listDataSources(device.id)).filter(
              (source) => source.protocol === DataSourceProtocol.REST,
            );
            return {
              device,
              sources,
              sourceId: initialSource(device, sources),
            };
          }),
        );
        if (active) {
          setCapped(capped);
          setDevices(found);
          selectDiscovered(found);
        }
      })
      .catch((err) => {
        if (active)
          setDiscoveryError(
            err instanceof Error ? err.message : translate("vehicles.vehicleDiscoveryFailed"),
          );
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      controller.abort();
    };
  });
  const targets = useMemo(
    () =>
      devices
        .filter((item) => item.sourceId)
        .map((item) => ({ deviceId: item.device.id, sourceId: item.sourceId })),
    [devices],
  );
  const { positions, error, setError } = useFleetPositions(
    targets,
    section === VehicleSection.LIVE,
  );
  useEffect(() => {
    if (!requestedDevice || !devices.length) return;
    const item = devices.find((item) => item.device.id === requestedDevice);
    if (!item) {
      setError(translate("vehicles.selectedVehicleIsUnavailableChooseAnAuthorizedVehicleFrom"));
      return;
    }
    const nextSection = requestedSection,
      nextSource = requestedSource
        ? (item.sources.find((source) => source.id === requestedSource)?.externalId ?? "")
        : item.sourceId;
    if (
      dirty &&
      (requestedDevice !== selected ||
        nextSource !== item.sourceId ||
        (nextSection && nextSection !== section))
    ) {
      setError(translate("vehicles.unsavedMonitoringChangesRetainedSaveOrReloadBeforeSwitching"));
      return;
    }
    if (requestedDevice !== selected) setSelected(requestedDevice);
    if (nextSection && nextSection !== section) setSection(nextSection);
    if (nextSource !== item.sourceId)
      setDevices((values) =>
        values.map((value) =>
          value.device.id === requestedDevice ? { ...value, sourceId: nextSource } : value,
        ),
      );
  }, [
    requestedDevice,
    requestedSource,
    requestedSection,
    selected,
    devices,
    dirty,
    section,
    setError,
  ]);
  const current = devices.find((item) => item.device.id === selected),
    latest = positions.find(
      (item) => item.deviceId === selected && item.sourceId === current?.sourceId,
    );
  const { settings, setSettings, settingsError, settingsLoading } = useMonitoringSettings(selected);
  function selectSource(item: FleetDevice, sourceId: string) {
    if (!canLeave()) return;
    setDirty(false);
    const source = item.sources.find((source) => source.externalId === sourceId);
    setDevices((values) =>
      values.map((value) =>
        value.device.id === item.device.id ? { ...value, sourceId: sourceId } : value,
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
  }
  const visible = devices.filter(
    (item) =>
      item.device.name.toLowerCase().includes(search.toLowerCase()) &&
      (filter === ALL_MOVEMENT_STATES ||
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
  const isTransportFeed = current?.device.metadata?.feedProvider === VehicleFeedProvider.HSL;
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
      {section !== VehicleSection.LIVE ? (
        <p role="status">
          {t("vehicles.liveFleetRefreshPausedWhileViewingHistoryOrEditingSettings")}
        </p>
      ) : null}
      <div className="vehicle-fleet-layout">
        <VehicleFleetList
          devices={visible}
          fleetSize={devices.length}
          positions={positions}
          selected={selected}
          search={search}
          onSearch={setSearch}
          filter={filter}
          onFilter={setFilter}
          speedUnavailable={Boolean(error) || section !== VehicleSection.LIVE}
          showEmpty={!loading && !discoveryError && !devices.length}
          onSelect={selectVehicle}
          onSourceSelect={selectSource}
        />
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
            {isTransportFeed ? (
              <Link to={`/devices/${selected}?tab=movement`}>{t("vehicles.deviceSource")}</Link>
            ) : (
              <Link to={`/devices/${selected}?tab=simulation`}>
                {t("vehicles.configureEmulator")}
              </Link>
            )}
          </header>
          <div className="action-row vehicle-console-tabs">
            {Object.values(VehicleSection).map((value) => (
              <button
                type="button"
                key={value}
                className={section === value ? "primary-button" : "ghost-button"}
                onClick={() => sectionChange(value)}
              >
                {value === VehicleSection.HISTORY
                  ? t("vehicles.tripsPlayback")
                  : value === VehicleSection.ZONES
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
          {section === VehicleSection.LIVE ? (
            <VehicleLiveSummary position={latest?.position} observed={isTransportFeed} />
          ) : null}
          {section === VehicleSection.LIVE ? (
            <TransportDetails context={latest?.position?.transport} />
          ) : null}
          {section === VehicleSection.HISTORY && target ? (
            <VehicleHistory
              key={`${selected}:${target.sourceId}`}
              target={target}
              settings={settings}
            />
          ) : null}
          {section === VehicleSection.ZONES && !settingsLoading && !settingsError ? (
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
