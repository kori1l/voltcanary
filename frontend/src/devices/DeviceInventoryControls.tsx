import { codeLabel } from "../shared/codeLabel";
import { ALL_FILTER } from "../shared/filterValues";
import { DeviceStatus } from "./devicesApi";
import { useTranslation } from "react-i18next";
import type { EntityOption } from "../components/EntitySelector";
import { CompactEntityFilter } from "../components/CompactEntityFilter";
import type { EntityOptionLoader } from "../components/usePagedEntityOptions";
import { ReadRefresh } from "../components/ReadRefresh";

interface Props {
  search: string;
  onSearch: (value: string) => void;
  location: string;
  locations: EntityOption[];
  loadLocations: EntityOptionLoader;
  onLocation: (id: string) => void;
  status: string;
  onStatus: (value: string) => void;
  view: string;
  onView: (value: string) => void;
  onClear: () => void;
  scope: string;
  refresh: () => Promise<unknown>;
}
export function DeviceInventoryControls(props: Props) {
  const { t } = useTranslation();
  const filtered = Boolean(
    props.search || props.location !== ALL_FILTER || props.status !== ALL_FILTER,
  );
  return (
    <div className="device-inventory-controls" aria-label={t("devices.inventoryControls")}>
      <input
        type="search"
        className="search-input"
        aria-label={t("devices.searchDevices")}
        placeholder={t("devices.searchDevices2")}
        value={props.search}
        onChange={(event) => props.onSearch(event.target.value)}
      />
      <CompactEntityFilter
        label={t("devices.filterByLocation")}
        allLabel={t("maintenance.allLocations")}
        value={props.location === ALL_FILTER ? "" : props.location}
        options={props.locations}
        loadOptions={props.loadLocations}
        onChange={props.onLocation}
      />
      <label>
        <span className="sr-only">{t("devices.registrationStatus")}</span>
        <select
          aria-label={t("devices.filterByRegistrationStatus")}
          value={props.status}
          onChange={(event) => props.onStatus(event.target.value)}
        >
          <option value={ALL_FILTER}>{t("devices.allStatuses")}</option>
          {Object.values(DeviceStatus).map((status) => (
            <option key={status} value={status}>
              {codeLabel(status)}
            </option>
          ))}
        </select>
      </label>
      <label>
        <span className="sr-only">{t("devices.inventoryView")}</span>
        <select value={props.view} onChange={(event) => props.onView(event.target.value)}>
          <option value="cards">{t("devices.cardsByLocation")}</option>
          <option value="table">{t("devices.compactTable")}</option>
        </select>
      </label>
      <details className="device-inventory-more">
        <summary>{t("devices.options")}</summary>
        <div className="device-inventory-popover">
          <ReadRefresh scope={props.scope} refresh={props.refresh} />
          <small>
            {t("devices.registrationStatusAndTelemetryFreshnessAreSeparateCountsReferTo")}
          </small>
        </div>
      </details>
      {filtered ? (
        <button type="button" className="ghost-button device-clear-filters" onClick={props.onClear}>
          {t("devices.clearFilters")}
        </button>
      ) : null}
    </div>
  );
}
