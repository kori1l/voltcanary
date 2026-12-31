import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { StrictMode, useEffect, useEffectEvent } from "react";
import { afterEach, expect, it, vi } from "vitest";
import * as rulesApi from "../../alerts/alertRulesApi";
import * as api from "../../alerts/alertsApi";
import * as notificationsApi from "../../alerts/notificationsApi";
import { clearTokens, setSession } from "../../api/client";
import * as devices from "../../devices/devicesApi";
import { useAlertConsoleData } from "./useAlertConsoleData";

afterEach(() => {
  cleanup();
  clearTokens();
  vi.restoreAllMocks();
});

it("loads rule pages independently of the inbox and reference lists", async () => {
  const rules = vi
    .spyOn(rulesApi, "listAlertRules")
    .mockImplementation(async (_filters, page = 0) =>
      Array.from(
        { length: page === 0 ? 100 : 1 },
        (_, i) => ({ id: `${page}-${i}` }) as rulesApi.AlertRule,
      ),
    );
  const channels = vi.spyOn(notificationsApi, "listNotificationChannels").mockResolvedValue([]);
  vi.spyOn(devices, "listDevices").mockResolvedValue([]);
  vi.spyOn(devices, "listLocations").mockResolvedValue([]);
  const { result } = renderHook(() => useAlertConsoleData({}));
  await waitFor(() => expect(result.current.rules.data).toHaveLength(100));
  expect(result.current.rulePaging.hasMore).toBe(true);
  act(() => result.current.rulePaging.selectPage(1));
  expect(result.current.rules.data).toBeNull();
  await waitFor(() => expect(result.current.rules.data?.[0].id).toBe("1-0"));
  expect(rules).toHaveBeenLastCalledWith({}, 1);
  expect(result.current.rulePaging.hasMore).toBe(false);
  expect(channels).toHaveBeenCalledTimes(1);
});

it("finishes summary and inbox loading after StrictMode replays the initial read", async () => {
  vi.spyOn(api, "listAlertPage").mockResolvedValue({
    content: [],
    page: 0,
    size: 100,
    totalPages: 1,
    hasNext: false,
    totalElements: 19,
  });
  const summary = vi.spyOn(api, "getAlertSummary").mockResolvedValue({
    total: 19,
    byStatus: { OPEN: 19 },
    bySeverity: { CRITICAL: 1 },
    byDevice: {},
    generatedAt: "2026-10-10T22:00:00Z",
  });
  vi.spyOn(rulesApi, "listAlertRules").mockResolvedValue([]);
  vi.spyOn(notificationsApi, "listNotificationChannels").mockResolvedValue([]);
  vi.spyOn(devices, "listDevices").mockResolvedValue([]);
  vi.spyOn(devices, "listLocations").mockResolvedValue([]);
  const { result } = renderHook(
    () => {
      const data = useAlertConsoleData({ limit: 100 });
      const load = useEffectEvent(() => data.load(false));
      useEffect(() => {
        void load();
      }, []);
      return data;
    },
    { wrapper: StrictMode },
  );
  await waitFor(() => expect(result.current.summary.data?.byStatus.OPEN).toBe(19));
  expect(result.current.summary.refreshing).toBe(false);
  expect(result.current.alerts.refreshing).toBe(false);
  expect(result.current.pagination?.totalElements).toBe(19);
  expect(summary).toHaveBeenCalledTimes(2);
});

it("reads rules and reference lists again after another user signs in", async () => {
  const session = (user: string) =>
    setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: user }))}.fixture`, "fixture");
  let owner = "first";
  const owned = async () => [{ id: owner }] as never[];
  vi.spyOn(rulesApi, "listAlertRules").mockImplementation(owned);
  vi.spyOn(notificationsApi, "listNotificationChannels").mockImplementation(owned);
  vi.spyOn(devices, "listDevices").mockImplementation(owned);
  vi.spyOn(devices, "listLocations").mockImplementation(owned);
  session("first");
  const { result } = renderHook(() => useAlertConsoleData({}));
  const owners = () =>
    [
      result.current.rules,
      result.current.channels,
      result.current.devices,
      result.current.locations,
    ].map((resource) => resource.data?.[0].id);
  await waitFor(() => expect(owners()).toEqual(Array(4).fill("first")));
  owner = "second";
  act(() => session("second"));
  await waitFor(() => expect(owners()).toEqual(Array(4).fill("second")));
});
