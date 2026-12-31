import {
  DeviceStatusAction,
  DeviceStatus,
  decommissionDevice,
  Device,
  disableDevice,
  enableDevice,
  getDevice,
  listLocations,
  Location,
} from "../devicesApi";
import { useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { locationLabel } from "./deviceDetailsFormatting";
import { useSectionResource } from "../../components/useSectionResource";
import { useActionConfirmation } from "../../components/useActionConfirmation";

const statusActionTitles = {
  enable: "devices.enableDevice",
  disable: "devices.disableDevice",
  decommission: "devices.decommissionDevice",
} as const;

export function useDeviceDetailsData(deviceId: string | undefined) {
  const { t } = useTranslation();
  const deviceSection = useSectionResource<Device>(deviceId);
  const locationSection = useSectionResource<Location[]>();
  const device = deviceSection.data;
  const setDevice = deviceSection.setData;
  const locations = locationSection.data ?? [];
  const confirmation = useActionConfirmation();
  const [statusBusy, setStatusBusy] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const locationById = useMemo(
    () => new Map(locations.map((location) => [location.id, locationLabel(location)])),
    [locations],
  );
  const locationName = device?.locationId
    ? (locationById.get(device.locationId) ?? t("pages.locationUnavailable"))
    : t("features.noLocation");

  async function loadDeviceContext(currentDeviceId = deviceId) {
    if (!currentDeviceId) {
      return null;
    }
    const [deviceResponse] = await Promise.all([
      deviceSection.load(() => getDevice(currentDeviceId)),
      locationSection.load(listLocations),
    ]);
    return deviceResponse;
  }

  async function changeDeviceStatus(action: DeviceStatusAction) {
    if (!deviceId) return;
    if (
      statusBusy ||
      (await confirmation.confirm({
        title: t(statusActionTitles[action]),
        object: device?.name ?? deviceId,
        impact:
          action === DeviceStatusAction.DECOMMISSION
            ? t("devices.retireThisDeviceFromActiveOperationsItsHistoryRemains")
            : t("devices.changeRegistrationStatusToValueTelemetryFreshnessIsReported", {
                value0:
                  action === DeviceStatusAction.ENABLE
                    ? DeviceStatus.ACTIVE
                    : DeviceStatus.DISABLED,
              }),
      })) === null
    )
      return;
    setStatusBusy(true);
    setError(null);
    try {
      const nextDevice =
        action === DeviceStatusAction.ENABLE
          ? await enableDevice(deviceId)
          : action === DeviceStatusAction.DISABLE
            ? await disableDevice(deviceId)
            : await decommissionDevice(deviceId);
      setDevice(nextDevice);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToUpdateDeviceStatus"),
      );
    } finally {
      setStatusBusy(false);
    }
  }

  return {
    confirmationDialog: confirmation.dialog,
    statusBusy,
    device,
    setDevice,
    locations,
    locationName,
    isLoading,
    setIsLoading,
    resource: deviceSection,
    locationResource: locationSection,
    actionError: error,
    error: error ?? deviceSection.error,
    setError,
    loadDeviceContext,
    changeDeviceStatus,
  };
}
