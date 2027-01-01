import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { updateDataSource } from "./devicesApi";
import { ApiError, apiRequest } from "../api/client";
import { DataSourceType } from "./deviceContract";
import { SourceStatus } from "./sourceConnection";
import { getSimulationStatus } from "../simulation/simulationApi";
import { DeviceActivationSummary, activationRoute } from "./DeviceActivationSummary";
import type { Device, DataSource } from "./devicesApi";
import { safeReturnTo } from "../app/consoleRouteContext";

vi.mock("../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../api/client")>()),
  apiRequest: vi.fn(),
}));
vi.mock("../simulation/simulationApi", async () => ({
  ...(await vi.importActual<typeof import("../simulation/simulationApi")>(
    "../simulation/simulationApi",
  )),
  ...{ getSimulationStatus: vi.fn() },
}));
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
});
const device = {
  id: "device-canonical",
  name: "New fridge",
  type: "FRIDGE",
  status: "ACTIVE",
} as Device;
const source: DataSource = {
  id: "source-canonical",
  deviceId: device.id,
  sourceType: "SMART_PLUG",
  protocol: "REST",
  externalId: "plug-1",
};
const owner = { ...source, status: SourceStatus.Active, configVersion: "1893456000000000011" };
const now = "2026-10-08T10:00:00Z";
const reading = { metric: "power", value: 0, unit: "W", recordedAt: now, receivedAt: now };
const evidence = {
  deviceId: device.id,
  dataSourceId: source.id,
  configVersion: owner.configVersion,
  evaluatedAt: now,
  readings: [reading],
};
it("pins the exact revision on profile updates", async () => {
  vi.mocked(apiRequest).mockResolvedValueOnce(owner);
  await updateDataSource(device.id, source.id, source, owner.configVersion);
  expect(apiRequest).toHaveBeenCalledWith(
    `/devices/${device.id}/data-sources/${source.id}?expectedConfigVersion=${owner.configVersion}`,
    expect.objectContaining({ method: "PATCH" }),
  );
});
it.each([
  { ...evidence, deviceId: "foreign" },
  { ...evidence, dataSourceId: "another" },
  { ...evidence, configVersion: "1893456000000000010" },
  { ...evidence, readings: [{ ...reading, recordedAt: "2026-10-09T10:00:00Z" }] },
  { ...evidence, readings: [{ ...reading, recordedAt: "2026-10-07T10:00:00Z" }] },
  { ...evidence, readings: [{ ...reading, value: null }] },
])("does not confirm mismatched, stale, future or malformed evidence %#", async (response) => {
  vi.mocked(apiRequest).mockResolvedValueOnce(owner).mockResolvedValueOnce(response);
  render(
    <MemoryRouter>
      <DeviceActivationSummary device={device} source={source} />
    </MemoryRouter>,
  );
  await vi.waitFor(() => expect(apiRequest).toHaveBeenCalledTimes(2));
  expect(screen.queryByText(/Source reading/)).not.toBeInTheDocument();
});
it("does not read telemetry for a disabled source", async () => {
  vi.mocked(apiRequest).mockResolvedValueOnce({ ...owner, status: SourceStatus.Disabled });
  render(
    <MemoryRouter>
      <DeviceActivationSummary device={device} source={source} />
    </MemoryRouter>,
  );
  await screen.findByText(/No measurement confirmed/);
  expect(apiRequest).toHaveBeenCalledTimes(1);
});
it("labels simulator telemetry separately", async () => {
  const simulated = { ...owner, sourceType: DataSourceType.SIMULATOR };
  vi.mocked(apiRequest).mockResolvedValueOnce(simulated).mockResolvedValueOnce(evidence);
  render(
    <MemoryRouter>
      <DeviceActivationSummary device={device} source={simulated} />
    </MemoryRouter>,
  );
  expect(await screen.findByText(/Simulated reading/)).toBeInTheDocument();
});
it("waits for the exact source and current revision", async () => {
  vi.mocked(apiRequest)
    .mockResolvedValueOnce(owner)
    .mockResolvedValueOnce({ ...evidence, readings: [] })
    .mockResolvedValueOnce(owner)
    .mockResolvedValueOnce(evidence);
  render(
    <MemoryRouter>
      <DeviceActivationSummary device={device} source={source} />
    </MemoryRouter>,
  );
  await screen.findByText(
    "No measurement confirmed. Connect the sender, then refresh measurements.",
  );
  expect(screen.getByText("Awaiting first confirmed measurement")).toBeInTheDocument();
  expect(screen.queryByText(/Source reading/)).not.toBeInTheDocument();
  await userEvent.click(screen.getByText("Refresh measurements"));
  expect(
    await screen.findByText(/Source reading · power 0 W · 2026-10-08T10:00:00Z/),
  ).toBeInTheDocument();
  expect(apiRequest).toHaveBeenLastCalledWith(
    `/telemetry/devices/${device.id}/sources/${source.id}/evidence?configVersion=${owner.configVersion}`,
    expect.anything(),
  );
  expect(getSimulationStatus).not.toHaveBeenCalled();
});
it("uses returned simulator failure and preserves an activation deep link through session recovery", async () => {
  vi.mocked(apiRequest).mockRejectedValue(new ApiError("No reading", 404));
  vi.mocked(getSimulationStatus).mockResolvedValue({
    runId: "run-canonical",
    status: "FAILED",
    generatedPoints: 0,
  } as Awaited<ReturnType<typeof getSimulationStatus>>);
  render(
    <MemoryRouter>
      <DeviceActivationSummary
        device={device}
        source={{ ...source, sourceType: DataSourceType.SIMULATOR }}
      />
    </MemoryRouter>,
  );
  expect(await screen.findByText(/Simulator: FAILED · run-canonical/)).toBeInTheDocument();
  const route = activationRoute(device.id, source.id);
  expect(safeReturnTo(route)).toBe(route);
  expect(screen.getByText("Review source credential action")).toHaveAttribute(
    "href",
    `/devices/${device.id}?tab=configuration`,
  );
});
