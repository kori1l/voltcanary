import { ALL_FILTER } from "../shared/filterValues";
import {
  formatMaintenanceStatus,
  toDateTimeLocalValue,
  formatShortDateTime,
  formatEnum,
  locationLabel,
  rangesOverlap,
} from "./calendarPresentation";
import { MaintenanceOperationStatus, MaintenanceOperation } from "./maintenanceApi";
import { Trans, useTranslation } from "react-i18next";
import { MaintenanceOutcomeEditor } from "./MaintenanceOutcomeEditor";
import { DeviceChoiceAdder } from "../devices/DeviceChoiceAdder";
import { MaintenanceFields, validMaintenanceInterval } from "./MaintenanceFields";
import { FormEvent, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { Dialog, DialogClose } from "../components/Dialog";
import { Device, Location } from "../devices/devicesApi";

export function MaintenanceOperationDetailsDrawer({
  operation,
  onClose,
  onEdit,
  onCancel,
  onFinish,
  onOutcomeSaved,
  isBusy,
}: {
  operation: MaintenanceOperation;
  onClose: () => void;
  onEdit: () => void;
  onCancel: () => void;
  onFinish: () => void;
  onOutcomeSaved: () => void;
  isBusy: boolean;
}) {
  const { t } = useTranslation();
  const canChange =
    operation.status === MaintenanceOperationStatus.ACTIVE ||
    operation.status === MaintenanceOperationStatus.SCHEDULED;
  const [outcomeDirty, setOutcomeDirty] = useState(false);
  const [outcomeBusy, setOutcomeBusy] = useState(false);
  return (
    <Dialog
      title={operation.title}
      onClose={onClose}
      busy={isBusy || outcomeBusy}
      dirty={outcomeDirty}
      wide
    >
      <p>
        <Trans
          i18nKey="maintenance.affectedDevices2"
          values={{ value0: operation.devices.length }}
        />
      </p>
      <div className="maintenance-detail-stack">
        <div className="maintenance-detail-hero">
          <span className={`status-pill status-pill-${operation.status.toLowerCase()}`}>
            {formatMaintenanceStatus(operation.status)}
          </span>
          <strong>
            {formatShortDateTime(operation.startAt)} - {formatShortDateTime(operation.endAt)}
          </strong>
          {operation.description ? <p>{operation.description}</p> : null}
        </div>
        <dl className="maintenance-detail-grid">
          <div>
            <dt>{t("maintenance.suppressAlerts")}</dt>
            <dd>{operation.suppressAlerts ? t("features.yes") : t("design.no")}</dd>
          </div>
          <div>
            <dt>{t("maintenance.excludeAnalytics")}</dt>
            <dd>{operation.excludeFromAnalytics ? t("features.yes") : t("design.no")}</dd>
          </div>
          <div>
            <dt>{t("maintenance.excludeMl")}</dt>
            <dd>{operation.excludeFromMl ? t("features.yes") : t("design.no")}</dd>
          </div>
          <div>
            <dt>{t("maintenance.updated")}</dt>
            <dd>{formatShortDateTime(operation.updatedAt)}</dd>
          </div>
          {operation.cancelledAt ? (
            <div>
              <dt>{t("maintenance.cancelled")}</dt>
              <dd>{formatShortDateTime(operation.cancelledAt)}</dd>
            </div>
          ) : null}
          {operation.cancellationReason ? (
            <div>
              <dt>{t("maintenance.cancelReason")}</dt>
              <dd>{operation.cancellationReason}</dd>
            </div>
          ) : null}
        </dl>
        <div className="maintenance-detail-device-list">
          <strong>{t("app.devices2")}</strong>
          {operation.devices.map((device) => (
            <Link to={`/devices/${device.deviceId}?tab=maintenance`} key={device.windowId}>
              <span>
                <b>{device.deviceName}</b>
                <small>
                  {device.deviceType ? formatEnum(device.deviceType) : t("maintenance.unknownType")}{" "}
                  - {device.locationName ?? t("features.noLocation")}
                </small>
              </span>
              <i className={`status-pill status-pill-${device.status.toLowerCase()}`}>
                {formatMaintenanceStatus(device.status)}
              </i>
            </Link>
          ))}
        </div>
        <MaintenanceOutcomeEditor
          operation={operation}
          onSaved={onOutcomeSaved}
          onDirtyChange={setOutcomeDirty}
          onBusyChange={setOutcomeBusy}
        />
        <div className="action-row">
          {canChange ? (
            <button className="primary-button" type="button" onClick={onEdit} disabled={isBusy}>
              {t("features.edit")}
            </button>
          ) : null}
          {operation.status === MaintenanceOperationStatus.ACTIVE ? (
            <button className="ghost-button" type="button" onClick={onFinish} disabled={isBusy}>
              {t("devices.finishNow")}
            </button>
          ) : null}
          {canChange ? (
            <button className="danger-button" type="button" onClick={onCancel} disabled={isBusy}>
              {t("maintenance.cancelOperation")}
            </button>
          ) : null}
        </div>
      </div>
    </Dialog>
  );
}

export interface MaintenanceOperationFormRequest {
  title: string;
  description: string;
  deviceIds: string[];
  startAt: string;
  endAt: string;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
}

export function MaintenanceOperationDrawer({
  mode,
  operation,
  devices: suppliedDevices,
  locations,
  typeByCode,
  operations,
  defaultStart,
  defaultEnd,
  error,
  defaultDeviceIds,
  isBusy,
  onClose,
  onSubmit,
}: {
  mode: "create" | "edit";
  operation: MaintenanceOperation | null;
  devices: Device[];
  locations: Location[];
  typeByCode: Map<string, string>;
  operations: MaintenanceOperation[];
  defaultStart: string;
  defaultEnd: string;
  error: string | null;
  defaultDeviceIds: string[];
  isBusy: boolean;
  onClose: () => void;
  onSubmit: (request: MaintenanceOperationFormRequest) => void;
}) {
  const { t } = useTranslation();
  const [discoveredDevices, setDiscoveredDevices] = useState<Device[]>([]);
  const devices = useMemo(
    () => [
      ...new Map(
        [...suppliedDevices, ...discoveredDevices].map((device) => [device.id, device]),
      ).values(),
    ],
    [suppliedDevices, discoveredDevices],
  );
  const [title, setTitle] = useState(operation?.title ?? t("devices.plannedMaintenance"));
  const [description, setDescription] = useState(operation?.description ?? "");
  const [startAt, setStartAt] = useState(
    operation ? toDateTimeLocalValue(new Date(operation.startAt)) : defaultStart,
  );
  const [endAt, setEndAt] = useState(
    operation ? toDateTimeLocalValue(new Date(operation.endAt)) : defaultEnd,
  );
  const [deviceSearch, setDeviceSearch] = useState("");
  const [locationFilter, setLocationFilter] = useState(ALL_FILTER);
  const [selectedDeviceIds, setSelectedDeviceIds] = useState<string[]>(
    operation?.devices.map((device) => device.deviceId) ?? defaultDeviceIds,
  );
  const [suppressAlerts, setSuppressAlerts] = useState(operation?.suppressAlerts ?? true);
  const [excludeFromAnalytics, setExcludeFromAnalytics] = useState(
    operation?.excludeFromAnalytics ?? true,
  );
  const [excludeFromMl, setExcludeFromMl] = useState(operation?.excludeFromMl ?? true);
  const locationById = useMemo(
    () => new Map(locations.map((location) => [location.id, locationLabel(location)])),
    [locations],
  );
  const visibleDevices = devices
    .filter((device) => locationFilter === ALL_FILTER || device.locationId === locationFilter)
    .filter(
      (device) =>
        !deviceSearch.trim() ||
        `${device.name} ${device.type}`.toLowerCase().includes(deviceSearch.trim().toLowerCase()),
    )
    .sort((left, right) => left.name.localeCompare(right.name));
  const conflicts = useMemo(() => {
    const start = new Date(startAt);
    const end = new Date(endAt);
    if (
      Number.isNaN(start.getTime()) ||
      Number.isNaN(end.getTime()) ||
      end <= start ||
      selectedDeviceIds.length === 0
    ) {
      return [];
    }
    const selected = new Set(selectedDeviceIds);
    return operations.filter((candidate) => {
      if (
        candidate.id === operation?.id ||
        candidate.status === MaintenanceOperationStatus.CANCELLED ||
        candidate.status === MaintenanceOperationStatus.FINISHED
      )
        return false;
      if (!candidate.devices.some((device) => selected.has(device.deviceId))) return false;
      return rangesOverlap(start, end, new Date(candidate.startAt), new Date(candidate.endAt));
    });
  }, [endAt, operation?.id, operations, selectedDeviceIds, startAt]);

  function toggleDevice(deviceId: string) {
    setSelectedDeviceIds((current) =>
      current.includes(deviceId) ? current.filter((id) => id !== deviceId) : [...current, deviceId],
    );
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!validMaintenanceInterval(startAt, endAt) || isBusy) return;
    onSubmit({
      title,
      description,
      deviceIds: selectedDeviceIds,
      startAt,
      endAt,
      suppressAlerts,
      excludeFromAnalytics,
      excludeFromMl,
    });
  }

  return (
    <Dialog
      title={mode === "edit" ? t("maintenance.editMaintenance") : t("devices.scheduleMaintenance")}
      onClose={onClose}
      busy={isBusy}
      guardChanges
      wide
      footer={
        <>
          <DialogClose />
          <button
            className="primary-button"
            type="submit"
            form="maintenance-operation-form"
            disabled={
              isBusy || selectedDeviceIds.length === 0 || !validMaintenanceInterval(startAt, endAt)
            }
          >
            {isBusy
              ? t("maintenance.saving")
              : mode === "edit"
                ? t("maintenance.saveChanges")
                : t("devices.scheduleMaintenance")}
          </button>
        </>
      }
    >
      <p>
        <Trans
          i18nKey="maintenance.selectedDevices2"
          values={{ value0: selectedDeviceIds.length }}
        />
      </p>
      <DeviceChoiceAdder
        onAdd={(device) => {
          setDiscoveredDevices((current) => [
            ...current.filter((item) => item.id !== device.id),
            device,
          ]);
          setSelectedDeviceIds((current) => [...new Set([...current, device.id])]);
        }}
      />
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      <form id="maintenance-operation-form" className="maintenance-drawer-form" onSubmit={submit}>
        <MaintenanceFields
          draft={{
            title,
            description,
            startAt,
            endAt,
            suppressAlerts,
            excludeFromAnalytics,
            excludeFromMl,
          }}
          onChange={(update) => {
            if (update.title !== undefined) setTitle(update.title);
            if (update.description !== undefined) setDescription(update.description);
            if (update.startAt !== undefined) setStartAt(update.startAt);
            if (update.endAt !== undefined) setEndAt(update.endAt);
            if (update.suppressAlerts !== undefined) setSuppressAlerts(update.suppressAlerts);
            if (update.excludeFromAnalytics !== undefined)
              setExcludeFromAnalytics(update.excludeFromAnalytics);
            if (update.excludeFromMl !== undefined) setExcludeFromMl(update.excludeFromMl);
          }}
        />{" "}
        <div className="maintenance-device-selector">
          <div className="maintenance-device-selector-toolbar">
            <label>
              {t("devices.searchDevices")}{" "}
              <input
                value={deviceSearch}
                onChange={(event) => setDeviceSearch(event.target.value)}
                placeholder={t("devices.searchDevices")}
              />
            </label>
            <label>
              {t("maintenance.deviceLocation")}{" "}
              <select
                value={locationFilter}
                onChange={(event) => setLocationFilter(event.target.value)}
              >
                <option value={ALL_FILTER}>{t("maintenance.allLocations")}</option>
                {locations.map((location) => (
                  <option value={location.id} key={location.id}>
                    {locationLabel(location)}
                  </option>
                ))}
              </select>
            </label>
            <button
              className="ghost-button"
              type="button"
              onClick={() => setSelectedDeviceIds(visibleDevices.map((device) => device.id))}
            >
              {t("maintenance.selectVisible")}
            </button>
          </div>
          <div className="maintenance-device-selector-list">
            {visibleDevices.map((device) => (
              <label className="maintenance-device-option" key={device.id}>
                <input
                  type="checkbox"
                  checked={selectedDeviceIds.includes(device.id)}
                  onChange={() => toggleDevice(device.id)}
                />
                <span>
                  <strong>{device.name}</strong>
                  <small>
                    {typeByCode.get(device.type) ?? formatEnum(device.type)} -{" "}
                    {device.locationId
                      ? (locationById.get(device.locationId) ?? t("maintenance.unknownLocation"))
                      : t("features.noLocation")}
                  </small>
                </span>
              </label>
            ))}
          </div>
        </div>
        {conflicts.length > 0 ? (
          <div className="maintenance-conflict-warning">
            <strong>
              <Trans
                i18nKey="maintenance.overlappingOperation2"
                values={{ value0: conflicts.length, value1: conflicts.length === 1 ? "" : "s" }}
              />
            </strong>
            <span>
              {conflicts
                .slice(0, 3)
                .map((conflict) => conflict.title)
                .join(", ")}
            </span>
          </div>
        ) : null}
      </form>
    </Dialog>
  );
}
