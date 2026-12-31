import {
  DashboardTimeMode,
  DashboardTimePreset,
  calendarTimePresets,
} from "../../../dashboards/dashboardTimeContract";
import { DashboardScopeMode } from "../../../dashboards/dashboardScopeContract";
import { useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { useConsoleQuery } from "../../../app/useConsoleQuery";
import type { RuntimeContext } from "../../../dashboards/dashboardsApi";
import type { DashboardTime } from "../../../dashboards/dashboardQueriesApi";
import { EntitySelector } from "../../../components/EntitySelector";
import {
  dashboardDeviceOptions,
  dashboardLocationOptions,
  workspaceDeviceOptions,
  workspaceLocationOptions,
} from "../model/dashboardEntityOptions";
export function runtimeFromUrl(params: URLSearchParams, defaults: RuntimeContext): RuntimeContext {
  const preset = params.get("period") as DashboardTime["preset"];
  const deviceId = params.get("deviceId"),
    locationId = params.get("locationId"),
    from = params.get("from"),
    to = params.get("to");
  const collaboration = defaults.scope?.workspaceId
    ? { workspaceId: defaults.scope.workspaceId, accountId: defaults.scope.accountId }
    : {};
  return {
    scope:
      params.get("scopeMode") === DashboardScopeMode.ALL
        ? { ...collaboration, mode: DashboardScopeMode.ALL }
        : deviceId
          ? {
              ...collaboration,
              mode: DashboardScopeMode.DYNAMIC,
              deviceIds: [deviceId],
            }
          : locationId
            ? {
                ...collaboration,
                mode: DashboardScopeMode.DYNAMIC,
                locationIds: [locationId],
                includeSubtree: true,
              }
            : defaults.scope,
    time:
      from !== null && to !== null
        ? {
            mode: DashboardTimeMode.FIXED,
            from,
            to,
            timezone: params.get("timezone") ?? defaults.time?.timezone ?? "UTC",
          }
        : preset
          ? {
              mode: calendarTimePresets.includes(preset)
                ? DashboardTimeMode.CALENDAR
                : DashboardTimeMode.RELATIVE,
              preset,
              timezone: params.get("timezone") ?? defaults.time?.timezone ?? "UTC",
            }
          : defaults.time,
  };
}
export function DashboardRuntimeControls({
  context,
  onDefaults,
  disabled = false,
}: {
  context: RuntimeContext;
  onDefaults?: (context: RuntimeContext) => void;
  disabled?: boolean;
}) {
  const { t } = useTranslation();
  const devices = useMemo(
    () =>
      context.scope?.workspaceId && context.scope.accountId
        ? workspaceDeviceOptions(context.scope.workspaceId, context.scope.accountId)
        : dashboardDeviceOptions,
    [context.scope?.workspaceId, context.scope?.accountId],
  );
  const locations = useMemo(
    () =>
      context.scope?.workspaceId && context.scope.accountId
        ? workspaceLocationOptions(context.scope.workspaceId, context.scope.accountId)
        : dashboardLocationOptions,
    [context.scope?.workspaceId, context.scope?.accountId],
  );
  const query = useConsoleQuery();
  const [preset, setPreset] = useState<DashboardTimePreset>(
    context.time?.preset ?? DashboardTimePreset.LAST_24_HOURS,
  );
  const [timezone, setTimezone] = useState(context.time?.timezone ?? "UTC");
  const [from, setFrom] = useState(context.time?.from?.slice(0, 16) ?? "");
  const [to, setTo] = useState(context.time?.to?.slice(0, 16) ?? "");
  const [fixed, setFixed] = useState(context.time?.mode === DashboardTimeMode.FIXED);
  const [error, setError] = useState<string | null>(null);
  const [deviceId, setDeviceId] = useState(context.scope?.deviceIds?.[0] ?? "");
  const [locationId, setLocationId] = useState(context.scope?.locationIds?.[0] ?? "");
  function apply(save = false) {
    try {
      new Intl.DateTimeFormat(undefined, { timeZone: timezone });
      if (
        fixed &&
        (!from ||
          !to ||
          Date.parse(from) >= Date.parse(to) ||
          Date.parse(to) - Date.parse(from) > 31 * 86400000)
      )
        throw new Error(t("features.chooseAPositiveIntervalOfAtMost31Days"));
      const time: DashboardTime = fixed
        ? {
            mode: DashboardTimeMode.FIXED,
            from: new Date(`${from}Z`).toISOString(),
            to: new Date(`${to}Z`).toISOString(),
            timezone,
          }
        : {
            mode: calendarTimePresets.includes(preset)
              ? DashboardTimeMode.CALENDAR
              : DashboardTimeMode.RELATIVE,
            preset,
            timezone,
          };
      const scope = deviceId
        ? { mode: DashboardScopeMode.DYNAMIC, deviceIds: [deviceId] }
        : locationId
          ? { mode: DashboardScopeMode.DYNAMIC, locationIds: [locationId], includeSubtree: true }
          : { mode: DashboardScopeMode.ALL };
      setError(null);
      if (save) onDefaults?.({ scope, time });
      else
        query.update({
          scopeMode: scope.mode,
          deviceId,
          locationId: deviceId ? null : locationId,
          period: fixed ? null : preset,
          timezone,
          from: fixed ? time.from : null,
          to: fixed ? time.to : null,
        });
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.invalidTimeContext"));
    }
  }
  return (
    <form
      className="dashboard-toolbar"
      onSubmit={(event) => {
        event.preventDefault();
        apply();
      }}
    >
      <EntitySelector
        label={t("features.runtimeDevice")}
        options={[]}
        value={deviceId}
        loadOptions={devices}
        disabled={disabled}
        onChange={(value) => {
          setDeviceId(value);
          setLocationId("");
        }}
      />
      <EntitySelector
        label={t("features.runtimeLocation")}
        options={[]}
        value={locationId}
        loadOptions={locations}
        disabled={disabled}
        onChange={(value) => {
          setLocationId(value);
          setDeviceId("");
        }}
      />
      <label>
        {t("features.timeMode")}{" "}
        <select
          disabled={disabled}
          value={fixed ? "fixed" : "preset"}
          onChange={(event) => setFixed(event.target.value === "fixed")}
        >
          <option value="preset">{t("devices.preset")}</option>
          <option value="fixed">{t("features.fixedUtcInterval")}</option>
        </select>
      </label>
      {fixed ? (
        <>
          <label>
            {t("features.fromUtc")}
            <input
              type="datetime-local"
              value={from}
              onChange={(event) => setFrom(event.target.value)}
            />
          </label>
          <label>
            {t("features.toUtc")}
            <input
              type="datetime-local"
              value={to}
              onChange={(event) => setTo(event.target.value)}
            />
          </label>
        </>
      ) : (
        <label>
          {t("features.period")}{" "}
          <select
            value={preset}
            onChange={(event) => setPreset(event.target.value as typeof preset)}
          >
            {[
              "LAST_1_HOUR",
              "LAST_6_HOURS",
              "LAST_24_HOURS",
              "LAST_7_DAYS",
              "LAST_30_DAYS",
              DashboardTimePreset.TODAY,
              DashboardTimePreset.WEEK_TO_DATE,
              DashboardTimePreset.MONTH_TO_DATE,
            ].map((value) => (
              <option key={value}>{value}</option>
            ))}
          </select>
        </label>
      )}
      <label>
        {t("features.timezone")}{" "}
        <input
          value={timezone}
          maxLength={80}
          onChange={(event) => setTimezone(event.target.value)}
        />
      </label>
      <button type="submit" className="ghost-button" disabled={disabled}>
        {t("features.applyRuntimeContext")}
      </button>
      {onDefaults ? (
        <button
          type="button"
          className="ghost-button"
          disabled={disabled}
          onClick={() => apply(true)}
        >
          {t("features.saveAsDraftDefaults")}
        </button>
      ) : null}
      <small>{t("features.runtimeChangesDoNotPublishDefaults")}</small>
      {error ? <p role="alert">{error}</p> : null}
    </form>
  );
}
