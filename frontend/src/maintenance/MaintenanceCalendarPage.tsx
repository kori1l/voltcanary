import { codeLabel } from "../shared/codeLabel";
import { ALL_FILTER } from "../shared/filterValues";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import {
  maintenanceFilterSchema,
  maintenanceStatusOptions,
  maintenanceCalendarPolicy,
} from "./maintenanceContract";
import {
  formatMaintenanceStatus,
  addDays,
  addHours,
  defaultsForCalendarSelection,
  buildTimelineSlots,
  toDateInputValue,
  toDateTimeLocalValue,
  formatDateRange,
  formatShortDateTime,
  locationLabel,
  matchesMaintenanceSearch,
} from "./calendarPresentation";
import { Trans, useTranslation } from "react-i18next";
import { useMaintenanceCommands } from "./useMaintenanceCommands";
import { MaintenanceTimelineGrid } from "./MaintenanceTimeline";
import { MaintenanceAgenda } from "./MaintenanceAgenda";
import { useMaintenanceRange } from "./useMaintenanceRange";
import { useMaintenanceReferences } from "./useMaintenanceReferences";
import {
  MaintenanceOperationDetailsDrawer,
  MaintenanceOperationDrawer,
} from "./MaintenanceDrawers";

import { useMemo, useRef, useState, useEffectEvent } from "react";

import { ConsoleRouteContext, useConsoleQuery } from "../app/useConsoleQuery";
import { useSectionResource } from "../components/useSectionResource";
import { SectionFeedback } from "../components/SectionFeedback";
import { PageNavigation } from "../components/PageNavigation";
import { MaintenanceInventoryFilters } from "./MaintenanceInventoryFilters";
import { useDebouncedValue } from "../components/useDebouncedValue";
import { useTaskEvidence } from "../aiAgent/taskEvidence";
import {
  getMaintenanceOperation,
  listMaintenanceOperations,
  MaintenanceOperation,
} from "./maintenanceApi";

const CalendarView = { TIMELINE: "timeline", AGENDA: "agenda" } as const;
type CalendarView = (typeof CalendarView)[keyof typeof CalendarView];

const statusOptions = maintenanceStatusOptions;

export function MaintenanceCalendarPage() {
  useTranslation();
  return (
    <ConsoleRouteContext fallbackPath="/maintenance">
      <MaintenanceCalendarScreen />
    </ConsoleRouteContext>
  );
}
function MaintenanceCalendarScreen() {
  const { t } = useTranslation();
  const query = useConsoleQuery();
  const [view, setView] = query.state<CalendarView>(
    "view",
    window.matchMedia?.(`(max-width: ${maintenanceCalendarPolicy.compactBreakpointPx}px)`).matches
      ? CalendarView.AGENDA
      : CalendarView.TIMELINE,
  );
  const {
    rangeStart,
    rangeEnd,
    rangeDayCount,
    shiftRange,
    setTodayRange,
    setStartFromInput,
    setEndFromInput,
  } = useMaintenanceRange(query);
  const {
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
  } = useMaintenanceReferences();
  const [search] = query.state<string>("q", "");
  const [locationFilter] = query.state<string>("locationId", ALL_FILTER);
  const [typeFilter] = query.state<string>("deviceType", ALL_FILTER);
  const [rawStatusFilter] = query.state<string>("status", ALL_FILTER);
  const statusFilter = maintenanceFilterSchema.parse(rawStatusFilter);
  const [includeCancelled] = query.flagState("includeCancelled");
  const [offsetValue] = query.state<string>("offset", "0");
  const offset = Number(offsetValue);
  const appliedSearch = useDebouncedValue(search.trim());
  const operationScope = JSON.stringify([
    rangeStart.toISOString(),
    rangeEnd.toISOString(),
    includeCancelled,
    locationFilter,
    statusFilter,
    offset,
  ]);
  const operationSection = useSectionResource<MaintenanceOperation[]>(operationScope);
  const operations = (operationSection.data ?? []).slice(
    0,
    maintenanceCalendarPolicy.operationPageRows,
  );
  const hasMoreOperations =
    (operationSection.data?.length ?? 0) > maintenanceCalendarPolicy.operationPageRows;
  const operationRequest = useRef<AbortController | null>(null);
  const hasOperations = operationSection.data !== null;
  const [selectedOperationId, setSelectedOperationId] = query.state<string | null>(
    "operationId",
    null,
  );
  const {
    drawerMode,
    editingOperation,
    createDefaults,
    isBusy,
    message,
    error,
    openCreateDrawer,
    openEditDrawer,
    closeFormDrawer,
    saveOperation,
    cancelOperation,
    finishOperation,
    dialog,
  } = useMaintenanceCommands({ reload: load, onSelect: setSelectedOperationId });
  const [isLoading, setIsLoading] = useState(true);

  const locationById = useMemo(
    () => new Map(locations.map((location) => [location.id, locationLabel(location)])),
    [locations],
  );
  const typeByCode = useMemo(
    () => new Map(deviceTypes.map((type) => [type.code, type.displayName])),
    [deviceTypes],
  );
  const selectedResource = useSectionResource<MaintenanceOperation>(selectedOperationId ?? "none");
  const selectedOperation =
    operations.find((operation) => operation.id === selectedOperationId) ?? selectedResource.data;
  const isListed = useEffectEvent((operationId: string) =>
    operations.some((operation) => operation.id === operationId),
  );
  useTriggeredEffect([operationScope], [selectedOperationId, selectedResource.load], () => {
    if (!selectedOperationId || isListed(selectedOperationId)) return;
    const controller = new AbortController();
    void selectedResource.load(() =>
      getMaintenanceOperation(selectedOperationId, controller.signal),
    );
    return () => controller.abort();
  });
  useTaskEvidence({
    names: {
      operation: selectedOperation?.title,
      location: locations.find((location) => location.id === locationFilter)?.name,
    },
    interval: { from: rangeStart.toISOString(), to: rangeEnd.toISOString() },
  });
  const timelineSlots = useMemo(
    () => buildTimelineSlots(rangeStart, rangeEnd),
    [rangeStart, rangeEnd],
  );

  const filteredDevices = useMemo(() => {
    const normalizedSearch = appliedSearch.toLowerCase();
    return devices
      .filter((device) => locationFilter === ALL_FILTER || device.locationId === locationFilter)
      .filter((device) => typeFilter === ALL_FILTER || device.type === typeFilter)
      .filter(
        (device) =>
          !normalizedSearch ||
          `${device.name} ${device.type} ${locationById.get(device.locationId ?? "") ?? ""}`
            .toLowerCase()
            .includes(normalizedSearch),
      )
      .sort((left, right) => left.name.localeCompare(right.name));
  }, [devices, locationById, locationFilter, appliedSearch, typeFilter]);

  const visibleOperations = useMemo(
    () =>
      operations
        .filter((operation) => {
          if (statusFilter !== ALL_FILTER && operation.status !== statusFilter) return false;
          if (locationFilter === ALL_FILTER && typeFilter === ALL_FILTER && !appliedSearch)
            return true;
          return operation.devices.some(
            (device) =>
              (locationFilter === ALL_FILTER || device.locationId === locationFilter) &&
              (typeFilter === ALL_FILTER || device.deviceType === typeFilter) &&
              matchesMaintenanceSearch(operation, device, appliedSearch),
          );
        })
        .sort(
          (left, right) => new Date(left.startAt).getTime() - new Date(right.startAt).getTime(),
        ),
    [operations, statusFilter, locationFilter, typeFilter, appliedSearch],
  );

  const loadSequence = useRef(0);
  async function load() {
    const sequence = ++loadSequence.current;
    operationRequest.current?.abort();
    const controller = new AbortController();
    operationRequest.current = controller;
    setIsLoading(true);
    await operationSection.load(
      () =>
        listMaintenanceOperations(
          {
            from: rangeStart.toISOString(),
            to: rangeEnd.toISOString(),
            includeCancelled,
            locationId: locationFilter === ALL_FILTER ? undefined : locationFilter,
            status: statusFilter === ALL_FILTER ? undefined : statusFilter,
            limit: maintenanceCalendarPolicy.operationPageRows + 1,
            offset,
          },
          controller.signal,
        ),
      (items) => !items.length,
    );
    if (sequence === loadSequence.current) setIsLoading(false);
  }
  const loadOperations = useEffectEvent(load);
  useTriggeredEffect([operationScope], [], () => {
    void loadOperations();
    return () => operationRequest.current?.abort();
  });

  return (
    <>
      {dialog}
      <header className="page-header page-header-row maintenance-page-header">
        <div>
          <h1>{t("app.maintenance2")}</h1>
          <p>{t("maintenance.planServiceWindowsAcrossAnyFleetIntervalAndControlDownstream")}</p>
        </div>
        <div className="header-actions">
          <button className="ghost-button" type="button" onClick={() => shiftRange(-1)}>
            {t("devices.previous")}
          </button>
          <button className="ghost-button" type="button" onClick={setTodayRange}>
            {t("maintenance.today")}
          </button>
          <button className="ghost-button" type="button" onClick={() => shiftRange(1)}>
            {t("devices.next")}
          </button>
          <select
            aria-label={t("maintenance.calendarView")}
            value={view}
            onChange={(event) => setView(event.target.value as CalendarView)}
          >
            <option value={CalendarView.TIMELINE}>{t("maintenance.timeline")}</option>
            <option value={CalendarView.AGENDA}>{t("maintenance.agenda")}</option>
          </select>
          <button
            className="ghost-button"
            type="button"
            onClick={() => void load()}
            disabled={isLoading}
          >
            {t("features.refresh")}
          </button>
          <button
            className="primary-button"
            type="button"
            disabled={!hasDevices}
            onClick={() => openCreateDrawer()}
          >
            {t("devices.scheduleMaintenance")}
          </button>
        </div>
      </header>

      <section className="maintenance-workspace compact-maintenance-workspace">
        <MaintenanceInventoryFilters
          search={search}
          onSearch={(value) => query.update({ q: value || null, offset: null }, true)}
          from={toDateInputValue(rangeStart)}
          to={toDateInputValue(addDays(rangeEnd, -1))}
          onFrom={setStartFromInput}
          onTo={setEndFromInput}
          location={locationFilter}
          locations={locations.map((l) => ({ id: l.id, name: locationLabel(l) }))}
          loadLocations={locationOptions}
          onLocation={(id) => query.update({ locationId: id || null, offset: null })}
          type={typeFilter}
          types={deviceTypes.map((t) => ({ id: t.code, name: codeLabel(t.code, t.displayName) }))}
          onType={(value) =>
            query.update({ deviceType: value === ALL_FILTER ? null : value, offset: null })
          }
          status={statusFilter}
          statuses={statusOptions}
          onStatus={(value) =>
            query.update({ status: value === ALL_FILTER ? null : value, offset: null })
          }
          cancelled={includeCancelled}
          onCancelled={(value) => query.update({ includeCancelled: value, offset: null })}
          onClear={() =>
            query.update({
              q: null,
              locationId: null,
              deviceType: null,
              status: null,
              includeCancelled: false,
              offset: null,
            })
          }
        />

        <section className="maintenance-calendar-panel">
          <div className="maintenance-calendar-title">
            <div>
              <h2>{formatDateRange(rangeStart, addDays(rangeEnd, -1))}</h2>
              <span>
                <Trans
                  i18nKey="maintenance.loadedPageOperationsLoadedDevicesDaysColumns"
                  values={{
                    value0: hasOperations ? visibleOperations.length : t("aiAgent.unavailable"),
                    value1: hasDevices ? filteredDevices.length : t("aiAgent.unavailable"),
                    value2: rangeDayCount,
                    value3: timelineSlots.length,
                  }}
                />
              </span>
            </div>
            {message ? <span className="success-message compact-message">{message}</span> : null}
          </div>
          {error ? <div className="error-message">{error}</div> : null}
          <SectionFeedback
            resource={operationSection}
            label={t("maintenance.maintenanceOperations")}
            onRetry={() => void load()}
          />
          <PageNavigation
            offset={offset}
            size={maintenanceCalendarPolicy.operationPageRows}
            hasMore={hasMoreOperations}
            loading={isLoading}
            loaded={visibleOperations.length}
            onChange={(next) => query.update({ offset: next || null })}
          />
          {hasMoreDevices ? (
            <button
              type="button"
              className="ghost-button"
              disabled={isLoadingRoster}
              onClick={() => void loadMoreDevices()}
            >
              {t("maintenance.loadMoreDevices")}
            </button>
          ) : null}
          {referenceError ? (
            <div className="error-message">
              {referenceError}
              <button type="button" className="ghost-button" onClick={() => void loadReferences()}>
                {t("maintenance.retryReferences")}
              </button>
            </div>
          ) : null}
          {selectedOperationId && !selectedOperation ? (
            <SectionFeedback
              resource={selectedResource}
              label={t("maintenance.selectedOperation")}
              onRetry={() =>
                void selectedResource.load(() => getMaintenanceOperation(selectedOperationId))
              }
            />
          ) : null}
          {isLoading ? (
            <div className="empty-state">{t("maintenance.loadingMaintenanceCalendar")}</div>
          ) : null}
          {!isLoading && hasDevices && view === CalendarView.TIMELINE ? (
            <>
              <MaintenanceTimelineGrid
                devices={filteredDevices}
                operations={visibleOperations}
                rangeStart={rangeStart}
                rangeEnd={rangeEnd}
                slots={timelineSlots}
                locationById={locationById}
                typeByCode={typeByCode}
                selectedOperationId={selectedOperationId}
                onSelect={setSelectedOperationId}
                onCreate={(deviceId, start, end) =>
                  openCreateDrawer(defaultsForCalendarSelection(deviceId, start, end))
                }
                onCancel={cancelOperation}
                onFinish={finishOperation}
                isBusy={isBusy}
              />
              <section
                className="maintenance-timeline-list"
                aria-label={t("maintenance.timelineOperations")}
              >
                <p className="muted-text">
                  {t("maintenance.shortWindowsUseAMinimumMarkerWidthExactIntervalsAnd")}
                </p>
                {visibleOperations.map((operation) => (
                  <button
                    type="button"
                    className="ghost-button maintenance-timeline-label"
                    key={operation.id}
                    onClick={() => setSelectedOperationId(operation.id)}
                  >
                    <strong>{operation.title}</strong>
                    <span>
                      {formatShortDateTime(operation.startAt)} –{" "}
                      {formatShortDateTime(operation.endAt)} ·{" "}
                      {formatMaintenanceStatus(operation.status)}
                    </span>
                  </button>
                ))}
              </section>
            </>
          ) : null}
          {!isLoading && hasOperations && view === CalendarView.AGENDA ? (
            <MaintenanceAgenda
              operations={visibleOperations}
              selectedOperationId={selectedOperationId}
              onSelect={setSelectedOperationId}
              onCancel={cancelOperation}
              onFinish={finishOperation}
              isBusy={isBusy}
            />
          ) : null}
        </section>
      </section>

      {selectedOperation && !drawerMode ? (
        <MaintenanceOperationDetailsDrawer
          operation={selectedOperation}
          onClose={() => setSelectedOperationId(null)}
          onEdit={() => openEditDrawer(selectedOperation)}
          onCancel={() => void cancelOperation(selectedOperation)}
          onFinish={() => void finishOperation(selectedOperation)}
          onOutcomeSaved={() => void load()}
          isBusy={isBusy}
        />
      ) : null}

      {drawerMode ? (
        <MaintenanceOperationDrawer
          mode={drawerMode}
          error={error}
          operation={editingOperation}
          devices={devices}
          locations={locations}
          typeByCode={typeByCode}
          operations={operations}
          defaultStart={createDefaults?.startAt ?? toDateTimeLocalValue(rangeStart)}
          defaultEnd={
            createDefaults?.endAt ??
            toDateTimeLocalValue(
              addHours(rangeStart, maintenanceCalendarPolicy.selectionDurationHours),
            )
          }
          defaultDeviceIds={createDefaults?.deviceIds ?? []}
          isBusy={isBusy}
          onClose={closeFormDrawer}
          onSubmit={saveOperation}
        />
      ) : null}
    </>
  );
}
