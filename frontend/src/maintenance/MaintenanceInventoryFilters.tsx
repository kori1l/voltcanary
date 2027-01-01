import { ALL_FILTER } from "../shared/filterValues";
import { MaintenanceOperationStatus } from "./maintenanceApi";
import { useTranslation } from "react-i18next";
import { CompactEntityFilter } from "../components/CompactEntityFilter";
import type { EntityOption } from "../components/EntitySelector";
import type { EntityOptionLoader } from "../components/usePagedEntityOptions";
import { formatMaintenanceStatus } from "./calendarPresentation";
import { maintenanceFilterSchema, type MaintenanceStatusFilter } from "./maintenanceContract";
interface Props {
  search: string;
  onSearch: (value: string) => void;
  from: string;
  to: string;
  onFrom: (value: string) => void;
  onTo: (value: string) => void;
  location: string;
  locations: EntityOption[];
  loadLocations: EntityOptionLoader;
  onLocation: (id: string) => void;
  type: string;
  types: EntityOption[];
  onType: (value: string) => void;
  status: MaintenanceStatusFilter;
  statuses: readonly MaintenanceStatusFilter[];
  onStatus: (value: MaintenanceStatusFilter) => void;
  cancelled: boolean;
  onCancelled: (value: boolean) => void;
  onClear: () => void;
}
const legendNames = {
  ACTIVE: "features.active2",
  SCHEDULED: "maintenance.status.SCHEDULED",
  FINISHED: "maintenance.status.FINISHED",
  CANCELLED: "maintenance.status.CANCELLED",
} as const;

export function MaintenanceInventoryFilters(p: Props) {
  const { t } = useTranslation();
  return (
    <section className="panel compact-console-controls">
      <div className="device-inventory-controls">
        <label className="compact-filter-search">
          <span className="sr-only">{t("features.search")}</span>
          <input
            type="search"
            value={p.search}
            onChange={(e) => p.onSearch(e.target.value)}
            placeholder={t("maintenance.deviceTypeLocation")}
          />
        </label>
        <label>
          <span className="sr-only">{t("devices.from")}</span>
          <input type="date" value={p.from} onChange={(e) => p.onFrom(e.target.value)} />
        </label>
        <label>
          <span className="sr-only">{t("devices.to")}</span>
          <input type="date" value={p.to} onChange={(e) => p.onTo(e.target.value)} />
        </label>
        <CompactEntityFilter
          label={t("devices.location")}
          allLabel={t("maintenance.allLocations")}
          value={p.location === ALL_FILTER ? "" : p.location}
          options={p.locations}
          loadOptions={p.loadLocations}
          onChange={p.onLocation}
        />
        <label>
          <span className="sr-only">{t("devices.type")}</span>
          <select value={p.type} onChange={(e) => p.onType(e.target.value)}>
            <option value={ALL_FILTER}>{t("features.allTypes")}</option>
            {p.types.map((t) => (
              <option key={t.id} value={t.id}>
                {t.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span className="sr-only">{t("devices.status")}</span>
          <select
            value={p.status}
            onChange={(e) => p.onStatus(maintenanceFilterSchema.parse(e.target.value))}
          >
            {p.statuses.map((s) => (
              <option key={s} value={s}>
                {s === ALL_FILTER ? t("devices.allStatuses") : formatMaintenanceStatus(s)}
              </option>
            ))}
          </select>
        </label>
        <button className="ghost-button" type="button" onClick={p.onClear}>
          {t("devices.clearFilters")}
        </button>
        <details className="device-inventory-more">
          <summary>{t("devices.options")}</summary>
          <div className="device-inventory-popover">
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={p.cancelled}
                onChange={(e) => p.onCancelled(e.target.checked)}
              />{" "}
              {t("maintenance.showCancelled")}
            </label>
            <small>{t("maintenance.searchAndTypeFilterTheLoadedOperationPageAndRoster")}</small>
            <div className="maintenance-legend">
              {(
                [
                  MaintenanceOperationStatus.ACTIVE,
                  MaintenanceOperationStatus.SCHEDULED,
                  MaintenanceOperationStatus.FINISHED,
                  MaintenanceOperationStatus.CANCELLED,
                ] as const
              ).map((s) => (
                <span key={s} className="maintenance-legend-item">
                  <i className={`legend-dot legend-${s.toLowerCase()}`} />
                  {t(legendNames[s])}
                </span>
              ))}
            </div>
          </div>
        </details>
      </div>
    </section>
  );
}
