import { t } from "../i18n";
import { consoleQuery, safeReturnTo } from "../app/consoleRouteContext";
import type { TaskEvidence } from "./taskEvidence";
export function buildAssistantContext(
  pathname: string,
  search: string,
  evidence: TaskEvidence = {},
) {
  const params = consoleQuery(pathname, search);
  const searchParams = Object.fromEntries(params);
  for (const key of ["from", "to"] as const) {
    const bound = evidence.interval?.[key];
    if (bound && Number.isFinite(Date.parse(bound))) searchParams[key] = bound;
  }
  const deviceMatch = pathname.match(/^\/devices\/([^/]+)/);
  const deviceId =
    deviceMatch && /^[a-zA-Z0-9_-]{1,128}$/.test(deviceMatch[1])
      ? deviceMatch[1]
      : (params.get("deviceId") ?? undefined);
  const page = deviceMatch
    ? t("devices.deviceDetails")
    : pathname === "/vehicles"
      ? t("app.vehicles2")
      : pathname === "/settings/ml"
        ? t("aiAgent.mlWorkspace")
        : pathname === "/maintenance"
          ? t("app.maintenance2")
          : pathname.startsWith("/alerts")
            ? t("app.alerts2")
            : pathname.startsWith("/devices")
              ? t("aiAgent.devices")
              : pathname.startsWith("/settings")
                ? t("app.settings2")
                : t("aiAgent.console");
  const names = Object.fromEntries(
    ["device", "dataset", "operation", "incident", "location"].flatMap((key) => {
      const name = evidence.names?.[key as keyof NonNullable<TaskEvidence["names"]>];
      return typeof name === "string" && name.length <= 200 ? [[key, name]] : [];
    }),
  );
  return {
    page,
    pageLabel: page,
    route: safeReturnTo(pathname),
    searchParams,
    deviceId,
    ...(pathname === "/vehicles" && params.has("latitude") && params.has("longitude")
      ? {
          vehiclePoint: {
            latitude: Number(params.get("latitude")),
            longitude: Number(params.get("longitude")),
          },
        }
      : {}),
    ...(pathname === "/vehicles" && params.get("dataSourceId")
      ? { sourceId: params.get("dataSourceId") }
      : {}),
    names,
  };
}
export function inspectAssistantContext(text: string): Record<string, unknown> {
  const value: unknown = text.trim() ? JSON.parse(text) : {};
  if (!value || typeof value !== "object" || Array.isArray(value))
    throw new Error(t("aiAgent.contextMustBeAJsonObject"));
  function check(item: unknown) {
    if (!item || typeof item !== "object") return;
    for (const [key, value] of Object.entries(item)) {
      if (/password|secret|api.?key|authorization|credential|token$/i.test(key))
        throw new Error(t("aiAgent.removeCredentialsFromAssistantContext"));
      check(value);
    }
  }
  check(value);
  return value as Record<string, unknown>;
}
export function redactAssistantDetails(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(redactAssistantDetails);
  if (!value || typeof value !== "object") return value;
  return Object.fromEntries(
    Object.entries(value).map(([key, value]) => [
      key,
      /password|secret|api.?key|authorization|credential|token$/i.test(key)
        ? "[redacted]"
        : redactAssistantDetails(value),
    ]),
  );
}
