import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import {
  listDevices,
  listDeviceTypes,
  listLocations,
  type Device,
  type DeviceType,
  type Location,
} from "../devices/devicesApi";
import { locationLabel } from "./calendarPresentation";
import { maintenanceCalendarPolicy } from "./maintenanceContract";

/** Devices, locations and device types that the calendar filters and forms offer. */
export function useMaintenanceReferences() {
  const { t } = useTranslation();
  const [devices, setDevices] = useState<Device[]>([]);
  const [locations, setLocations] = useState<Location[]>([]);
  const [deviceTypes, setDeviceTypes] = useState<DeviceType[]>([]);
  const [hasDevices, setHasDevices] = useState(false);
  const [hasMoreDevices, setHasMoreDevices] = useState(false);
  const [isLoadingRoster, setIsLoadingRoster] = useState(false);
  const [referenceError, setReferenceError] = useState<string | null>(null);
  const referencesGeneration = useRef(0);
  const rosterOffset = useRef(0);
  async function loadReferences() {
    const sequence = ++referencesGeneration.current;
    const results = await Promise.allSettled([
      listDevices({ limit: maintenanceCalendarPolicy.rosterPageRows + 1 }),
      listLocations({ limit: maintenanceCalendarPolicy.rosterPageRows + 1 }),
      listDeviceTypes(),
    ]);
    if (sequence !== referencesGeneration.current) return;
    const [deviceResult, locationResult, typeResult] = results;
    if (deviceResult.status === "fulfilled") {
      setDevices(deviceResult.value.slice(0, maintenanceCalendarPolicy.rosterPageRows));
      rosterOffset.current = maintenanceCalendarPolicy.rosterPageRows;
      setHasMoreDevices(deviceResult.value.length > maintenanceCalendarPolicy.rosterPageRows);
      setHasDevices(true);
    }
    if (locationResult.status === "fulfilled")
      setLocations(locationResult.value.slice(0, maintenanceCalendarPolicy.rosterPageRows));
    if (typeResult.status === "fulfilled") setDeviceTypes(typeResult.value);
    const failures = results.flatMap((result, index) =>
      result.status === "rejected"
        ? [[t("app.devices2"), t("maintenance.locations"), t("maintenance.deviceTypes")][index]]
        : [],
    );
    setReferenceError(
      failures.length
        ? t("maintenance.valueUnavailableRetryReferencesLoadedCountsDoNotRepresent", {
            value0: failures.join(", "),
          })
        : null,
    );
  }
  async function loadMoreDevices() {
    if (isLoadingRoster || !hasMoreDevices) return;
    setIsLoadingRoster(true);
    try {
      const records = await listDevices({
        limit: maintenanceCalendarPolicy.rosterPageRows + 1,
        offset: rosterOffset.current,
      });
      setDevices((current) => [
        ...new Map(
          [...current, ...records.slice(0, maintenanceCalendarPolicy.rosterPageRows)].map(
            (device) => [device.id, device],
          ),
        ).values(),
      ]);
      rosterOffset.current += maintenanceCalendarPolicy.rosterPageRows;
      setHasMoreDevices(records.length > maintenanceCalendarPolicy.rosterPageRows);
    } catch {
      setReferenceError(
        t("maintenance.moreDeviceChoicesUnavailableRetryLoadingTheRosterundefined"),
      );
    } finally {
      setIsLoadingRoster(false);
    }
  }
  async function locationOptions({
    search,
    offset,
    limit,
    signal,
  }: {
    search: string;
    offset: number;
    limit: number;
    signal: AbortSignal;
  }) {
    const records = await listLocations({ search: search || undefined, offset, limit }, signal);
    if (signal.aborted) throw new DOMException("Obsolete locations", "AbortError");
    setLocations((current) => [
      ...new Map([...current, ...records].map((location) => [location.id, location])).values(),
    ]);
    return records.map((location) => ({ id: location.id, name: locationLabel(location) }));
  }
  const loadInitialReferences = useEffectEvent(loadReferences);
  useEffect(() => {
    void loadInitialReferences();
    return () => {
      referencesGeneration.current++;
    };
  }, []);
  return {
    devices,
    hasDevices,
    hasMoreDevices,
    isLoadingRoster,
    loadMoreDevices,
    locations,
    locationOptions,
    deviceTypes,
    referenceError,
    loadReferences,
  };
}
