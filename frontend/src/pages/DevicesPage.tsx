import { DeviceCsvImportDialog } from "../devices/DeviceCsvImportDialog";
import { DeviceRoomBoard } from "../devices/DeviceRoomBoard";
import { useDeviceReferences } from "../devices/useDeviceReferences";
import { ALL_FILTER } from "../shared/filterValues";
import { ResourceStatus, useSectionResource } from "../components/useSectionResource";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { Trans, useTranslation } from "react-i18next";
import { DeviceCreationWizard } from "../devices/DeviceCreationWizard";
import { locationLabel, downloadText } from "../devices/deviceInventoryPresentation";
import { DeviceInventoryTable } from "../devices/DeviceInventoryTable";
import { useMemo, useRef, useState, useEffectEvent } from "react";
import { Link } from "react-router-dom";
import { Device, exportDevicesCsv, listDevices } from "../devices/devicesApi";
import { useInventoryEvidence } from "../devices/useInventoryEvidence";
import { SectionFeedback } from "../components/SectionFeedback";
import { DeviceInventoryControls } from "../devices/DeviceInventoryControls";
import { useEvidenceClock } from "../components/useEvidenceClock";
import { useConsoleQuery } from "../app/useConsoleQuery";
import { useDebouncedValue } from "../components/useDebouncedValue";
import { PageNavigation } from "../components/PageNavigation";
import { useTaskEvidence } from "../aiAgent/taskEvidence";

export function DevicesPage() {
  const { t } = useTranslation();
  const references = useDeviceReferences();
  const { ownerAccount, locations, deviceTypes, setLocations, locationOptions } = references;
  const query = useConsoleQuery();
  const [search] = query.state<string>("q", "");
  const [locationFilter] = query.state<string>("locationId", ALL_FILTER);
  const [statusFilter] = query.state<string>("status", ALL_FILTER);
  const [offsetValue] = query.state<string>("offset", "0");
  const searchApplied = useDebouncedValue(search.trim());
  const lastOffset = useRef(Number(offsetValue));
  const applyingSearch = searchApplied !== search.trim();
  if (!applyingSearch) lastOffset.current = Number(offsetValue);
  const offset = applyingSearch ? lastOffset.current : Number(offsetValue);
  const inventoryScope = JSON.stringify([searchApplied, locationFilter, statusFilter, offset]);
  const inventory = useSectionResource<Device[]>(inventoryScope);
  const devices = (inventory.data ?? []).slice(0, 100);
  const hasMore = (inventory.data?.length ?? 0) > 100;
  const inventoryRequest = useRef<AbortController | null>(null);

  const evidence = useInventoryEvidence(inventoryScope);
  const { latestByDevice, riskByDevice } = evidence;
  useEvidenceClock();
  const [isCsvOpen, setIsCsvOpen] = useState(false);
  const [inventoryView, setInventoryView] = query.state<string>("view", "cards");
  const isLoading = inventory.status === ResourceStatus.LOADING || inventory.refreshing;
  const hasInventory = inventory.data !== null;
  const loadSequence = useRef(0);
  const [error, setError] = useState<string | null>(null);

  const locationById = useMemo(
    () => new Map(locations.map((location) => [location.id, locationLabel(location)])),
    [locations],
  );
  const typeByCode = useMemo(
    () => new Map(deviceTypes.map((deviceType) => [deviceType.code, deviceType.displayName])),
    [deviceTypes],
  );
  useTaskEvidence({
    names: { location: locations.find((location) => location.id === locationFilter)?.name },
  });
  async function load() {
    const generation = ++loadSequence.current;
    inventoryRequest.current?.abort();
    const controller = new AbortController();
    inventoryRequest.current = controller;
    const page = await inventory.load(
      () =>
        listDevices(
          {
            search: searchApplied || undefined,
            locationId: locationFilter === ALL_FILTER ? undefined : locationFilter,
            status: statusFilter === ALL_FILTER ? undefined : statusFilter,
            limit: 101,
            offset,
          },
          controller.signal,
        ),
      (items) => !items.length,
    );
    if (generation !== loadSequence.current || controller.signal.aborted) return false;
    return page ? evidence.load(page.slice(0, 100)) : false;
  }

  async function refreshInventory() {
    const results = await Promise.all([load(), references.load()]);
    return results[0];
  }

  const loadInventory = useEffectEvent(load);
  useTriggeredEffect([inventoryScope], [], () => {
    void loadInventory();
    return () => inventoryRequest.current?.abort();
  });

  async function onExportDevicesCsv() {
    setError(null);
    try {
      downloadText(await exportDevicesCsv(), "devices.csv", "text/csv");
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("pages.failedToExportDevices"),
      );
    }
  }

  return (
    <>
      <header className="page-header page-header-row">
        <div>
          <h1>{t("app.devices2")}</h1>
          <p>{t("pages.devicesConnectedToYourAccount")}</p>
        </div>
        <div className="header-actions">
          <Link className="ghost-button" to="/devices/deletions">
            {t("pages.deletedDevices")}
          </Link>
          <button
            className="ghost-button"
            type="button"
            onClick={() => void refreshInventory()}
            disabled={isLoading}
          >
            {t("pages.refreshDevices")}
          </button>
          <button className="ghost-button" type="button" onClick={() => setIsCsvOpen(true)}>
            {t("pages.importCsv")}
          </button>
          <button className="ghost-button" type="button" onClick={() => void onExportDevicesCsv()}>
            {t("devices.exportCsv")}
          </button>
          <DeviceCreationWizard
            ownerAccount={ownerAccount}
            locations={locations}
            deviceTypes={deviceTypes}
            referencesReady={references.ready}
            setLocations={setLocations}
            locationOptions={locationOptions}
            onCreated={load}
          />
        </div>
      </header>

      <section className="panel inventory-panel inventory-panel-compact">
        <DeviceInventoryControls
          search={search}
          onSearch={(value) => query.update({ q: value || null, offset: null }, true)}
          location={locationFilter}
          locations={locations.map((location) => ({
            id: location.id,
            name: locationLabel(location),
          }))}
          loadLocations={locationOptions}
          onLocation={(id) => query.update({ locationId: id || null, offset: null })}
          status={statusFilter}
          onStatus={(value) =>
            query.update({ status: value === ALL_FILTER ? null : value, offset: null })
          }
          view={inventoryView}
          onView={setInventoryView}
          scope={inventoryScope}
          refresh={refreshInventory}
          onClear={() => query.update({ q: null, locationId: null, status: null, offset: null })}
        />
        <SectionFeedback
          resource={inventory}
          label={t("app.devices")}
          onRetry={() => void refreshInventory()}
        />
        {applyingSearch ? <p role="status">{t("components.applyingSearch")}</p> : null}
        {references.error ? (
          <details className="inventory-reference-warning">
            <summary>{t("pages.someDeviceOptionsAreUnavailable")}</summary>
            <p>{references.error}</p>
            <button type="button" className="ghost-button" onClick={() => void references.load()}>
              {t("maintenance.retryReferences")}
            </button>
          </details>
        ) : null}
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        {!isLoading && hasInventory && devices.length === 0 ? (
          <div className="empty-state">
            <strong>{t("maintenance.noDevicesMatchTheseFilters")}</strong>
            <span>{t("pages.clearSearchOrAddANewDevice")}</span>
          </div>
        ) : inventoryView === "table" ? (
          <DeviceInventoryTable
            devices={devices}
            locationById={locationById}
            typeByCode={typeByCode}
            latestByDevice={latestByDevice}
            riskByDevice={riskByDevice}
            evidence={evidence}
          />
        ) : (
          <DeviceRoomBoard
            devices={devices}
            locations={locations}
            locationById={locationById}
            typeByCode={typeByCode}
            evidence={evidence}
          />
        )}
        <footer className="device-inventory-footer">
          {hasMore || offset > 0 ? (
            <PageNavigation
              offset={offset}
              size={100}
              hasMore={hasMore}
              loading={isLoading || applyingSearch}
              loaded={devices.length}
              onChange={(next) => query.update({ offset: next || null })}
            />
          ) : hasInventory ? (
            <small>
              <Trans i18nKey="pages.devicesOnThisPage2" values={{ value0: devices.length }} />
            </small>
          ) : null}
        </footer>
      </section>

      {isCsvOpen ? (
        <DeviceCsvImportDialog onClose={() => setIsCsvOpen(false)} onImported={load} />
      ) : null}
    </>
  );
}
