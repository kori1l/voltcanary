import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import * as telemetry from "../../../telemetry/telemetryApi";
import * as variables from "../../device-variables/variablesApi";
import * as business from "../model/dashboardBusinessApi";
import { useWidgetMetricOptions } from "./useWidgetMetricOptions";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function metric(name: string): telemetry.TelemetryMetricMetadata {
  return { name, unit: "W", type: "number", min: 0, max: 100, displayName: name };
}

it("keeps the current device choices when an old request finishes late", async () => {
  let resolveOld!: (items: telemetry.TelemetryMetricMetadata[]) => void;
  const old = new Promise<telemetry.TelemetryMetricMetadata[]>((resolve) => {
    resolveOld = resolve;
  });
  const read = vi
    .spyOn(telemetry, "getTelemetryMetrics")
    .mockReturnValueOnce(old)
    .mockResolvedValueOnce([metric("current")]);
  const { result, rerender } = renderHook(
    ({ id }) => useWidgetMetricOptions("latest-value", { mode: "FIXED", deviceIds: [id] }, true),
    { initialProps: { id: "old-device" } },
  );
  const oldSignal = read.mock.calls[0][3];
  rerender({ id: "current-device" });
  await waitFor(() => expect(result.current.metrics).toEqual([metric("current")]));
  expect(oldSignal?.aborted).toBe(true);
  await act(async () => resolveOld([metric("obsolete")]));
  expect(result.current.metrics).toEqual([metric("current")]);
});

it("clears private variable choices when switching to a workspace binding", async () => {
  let rejectOld!: (error: Error) => void;
  vi.spyOn(variables, "variableDescriptors").mockReturnValue(
    new Promise((_, reject) => {
      rejectOld = reject;
    }),
  );
  vi.spyOn(telemetry, "getTelemetryMetrics").mockResolvedValue([metric("private")]);
  const workspaceRead = vi
    .spyOn(business, "workspaceTelemetryMetrics")
    .mockResolvedValue([metric("shared")]);
  const { result, rerender } = renderHook(
    ({ workspace }) =>
      useWidgetMetricOptions(
        "time-series",
        {
          mode: "FIXED",
          deviceIds: ["device"],
          ...(workspace ? { workspaceId: "team", accountId: "account" } : {}),
        },
        true,
      ),
    { initialProps: { workspace: false } },
  );
  rerender({ workspace: true });
  await waitFor(() => expect(result.current.metrics).toEqual([metric("shared")]));
  await act(async () => rejectOld(new Error("obsolete private lookup failed")));
  expect(result.current.variableOptions).toEqual([]);
  expect(result.current.variableError).toBe("");
  expect(workspaceRead).toHaveBeenCalledWith(
    "team",
    "account",
    "device",
    expect.any(String),
    expect.any(String),
    expect.any(AbortSignal),
  );
});
