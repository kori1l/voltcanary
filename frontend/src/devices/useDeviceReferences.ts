import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { locationLabel } from "./deviceInventoryPresentation";
import {
  getCurrentDeviceAccount,
  listDeviceTypes,
  listLocations,
  type DeviceAccount,
  type DeviceType,
  type Location,
} from "./devicesApi";

const LOCATION_PAGE_SIZE = 200;

/** Locations, device types and the owner account that the inventory and the device wizard need. */
export function useDeviceReferences() {
  const { t } = useTranslation();
  const [ownerAccount, setOwnerAccount] = useState<DeviceAccount | null>(null);
  const [locations, setLocations] = useState<Location[]>([]);
  const [deviceTypes, setDeviceTypes] = useState<DeviceType[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  const generation = useRef(0);

  async function load() {
    const current = ++generation.current;
    const [locationResult, typeResult, accountResult] = await Promise.allSettled([
      listLocations({ limit: LOCATION_PAGE_SIZE }),
      listDeviceTypes(),
      getCurrentDeviceAccount(),
    ]);
    if (current !== generation.current) return;
    if (
      accountResult.status === "fulfilled" &&
      typeof accountResult.value.id === "string" &&
      typeof accountResult.value.userId === "string"
    )
      setOwnerAccount(accountResult.value);
    if (locationResult.status === "fulfilled") setLocations(locationResult.value);
    if (typeResult.status === "fulfilled") setDeviceTypes(typeResult.value);
    const unavailable = [
      ...(locationResult.status === "rejected" ? [t("features.locations")] : []),
      ...(typeResult.status === "rejected" ? [t("maintenance.deviceTypes")] : []),
      ...(accountResult.status === "rejected" ? [t("pages.accountRecoveryScope")] : []),
    ];
    setError(
      unavailable.length
        ? t("pages.valueUnavailableRetryTheseReferences", { value0: unavailable.join(", ") })
        : null,
    );
    setReady(true);
  }

  const loadInitial = useEffectEvent(load);
  useEffect(() => {
    void loadInitial();
    return () => {
      generation.current++;
    };
  }, []);

  /** Searches all locations and remembers the found ones, so that their names can be shown. */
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

  return {
    ownerAccount,
    locations,
    setLocations,
    deviceTypes,
    error,
    ready,
    load,
    locationOptions,
  };
}
