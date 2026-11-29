import { render, screen, fireEvent } from "@testing-library/react";
import { it, expect, vi } from "vitest";
import { DeviceSetupResult } from "./DeviceSetupResult";
import { readDeviceSetup } from "./deviceSetupApi";
vi.mock("./deviceSetupApi", () => ({ readDeviceSetup: vi.fn() }));

it("does not claim live data until the authorized status read confirms fresh evidence", async () => {
  vi.mocked(readDeviceSetup).mockResolvedValue({
    deviceId: "bus",
    sourceId: "hsl-bus",
    setupStatus: "TELEMETRY_READY",
    freshness: "FRESH",
  });
  render(<DeviceSetupResult deviceId="bus" initialStatus="WAITING_FOR_DATA" />);
  expect(
    screen.getByText(
      new RegExp(
        "Device and source connected\\. Waiting for fresh data; telemetry delivery has not been confirmed yet\\.",
        "",
      ),
    ),
  ).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Check incoming data" }));
  expect(
    await screen.findByText(
      new RegExp("Device and source connected\\. Fresh real telemetry received\\.", ""),
    ),
  ).toBeInTheDocument();
  expect(readDeviceSetup).toHaveBeenCalledWith("bus", expect.any(AbortSignal));
});
