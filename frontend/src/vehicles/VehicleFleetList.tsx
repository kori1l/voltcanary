import { codeLabel } from "../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { DataSource, Device } from "../devices/devicesApi";
import i18n from "../i18n";
import { MovementState, movementState } from "./monitoringModel";
import type { LatestPosition } from "./positionApi";
import { VehicleCurrentSpeed } from "./VehicleCurrentSpeed";
import { ALL_MOVEMENT_STATES, type MovementFilter } from "./vehicleContract";

export interface FleetDevice {
  device: Device;
  sources: DataSource[];
  sourceId: string;
}

/** Fleet sidebar: the filters and the vehicles that match them. */
export function VehicleFleetList({
  devices,
  fleetSize,
  positions,
  selected,
  search,
  onSearch,
  filter,
  onFilter,
  speedUnavailable,
  showEmpty,
  onSelect,
  onSourceSelect,
}: {
  devices: FleetDevice[];
  fleetSize: number;
  positions: LatestPosition[];
  selected: string;
  search: string;
  onSearch: (search: string) => void;
  filter: MovementFilter;
  onFilter: (filter: MovementFilter) => void;
  speedUnavailable: boolean;
  showEmpty: boolean;
  onSelect: (deviceId: string) => void;
  onSourceSelect: (item: FleetDevice, sourceId: string) => void;
}) {
  const { t } = useTranslation();
  return (
    <aside className="vehicle-fleet-sidebar" aria-label={t("vehicles.vehicleFiltersAndList")}>
      <div className="vehicle-fleet-filters">
        <label>
          {t("vehicles.searchVehicles")}{" "}
          <input
            type="search"
            placeholder={t("vehicles.nameOrVehicleId")}
            value={search}
            onChange={(event) => onSearch(event.target.value)}
          />
        </label>
        <label>
          {t("vehicles.movementStatus")}{" "}
          <select
            value={filter}
            onChange={(event) => onFilter(event.target.value as MovementFilter)}
          >
            {[
              ALL_MOVEMENT_STATES,
              MovementState.MOVING,
              MovementState.PARKED,
              MovementState.STALE,
              MovementState.NO_DATA,
              MovementState.UNKNOWN,
            ].map((state) => (
              <option key={state} value={state}>
                {codeLabel(state)}
              </option>
            ))}
          </select>
        </label>
        <span className="vehicle-fleet-count">
          <Trans i18nKey="vehicles.vehicles5sVisibleLiveRefresh2" values={{ value0: fleetSize }} />
        </span>
      </div>
      <div className="vehicle-fleet-list">
        {devices.map((item) => {
          const point = positions.find(
            (point) => point.deviceId === item.device.id && point.sourceId === item.sourceId,
          );
          return (
            <article key={item.device.id} className={selected === item.device.id ? "selected" : ""}>
              <button
                type="button"
                className="vehicle-fleet-select"
                aria-label={item.device.name}
                aria-pressed={selected === item.device.id}
                onClick={() => onSelect(item.device.id)}
              >
                <span className="vehicle-fleet-item-heading">
                  <strong>{item.device.name}</strong>
                  <span className="vehicle-fleet-status">{codeLabel(movementState(point))}</span>
                </span>
                {point?.position ? (
                  <small>
                    <VehicleCurrentSpeed latest={point} unavailable={speedUnavailable} />
                    <time dateTime={point.position.recordedAt}>
                      {new Date(point.position.recordedAt).toLocaleString(i18n.resolvedLanguage)}
                    </time>
                  </small>
                ) : null}
              </button>
              {item.sources.length !== 1 ? (
                <label>
                  {t("vehicles.gpsSource")}{" "}
                  <select
                    value={item.sourceId}
                    onChange={(event) => onSourceSelect(item, event.target.value)}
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
        {showEmpty ? (
          <p>{t("vehicles.noVehiclesCreateAnAutomobileInDevicesAndConfigureIts")}</p>
        ) : null}
      </div>
    </aside>
  );
}
