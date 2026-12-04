import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { DeviceDeletionAction } from "./DeviceDeletionAction";
import { requestDeviceDeletion } from "../devicesApi";

vi.mock("../devicesApi", async () => ({
  ...(await vi.importActual<typeof import("../devicesApi")>("../devicesApi")),
  ...{ requestDeviceDeletion: vi.fn() },
}));
beforeEach(() => vi.resetAllMocks());
function show() {
  render(
    <MemoryRouter>
      <Routes>
        <Route path="/" element={<DeviceDeletionAction deviceId="fixture" name="Test bus" />} />
        <Route path="/devices/deletions" element={<p>Deletion progress</p>} />
      </Routes>
    </MemoryRouter>,
  );
}
it("cancels without deleting and preserves history by default", async () => {
  show();
  fireEvent.click(screen.getByRole("button", { name: "Delete device" }));
  expect(screen.getByLabelText("Keep history for the deleted device")).toBeChecked();
  fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
  expect(requestDeviceDeletion).not.toHaveBeenCalled();
  vi.mocked(requestDeviceDeletion).mockResolvedValue({ deviceId: "fixture", status: "PENDING" });
  fireEvent.click(screen.getByRole("button", { name: "Delete device" }));
  fireEvent.click(screen.getByRole("button", { name: "Delete device, keep history" }));
  expect(await screen.findByText("Deletion progress")).toBeInTheDocument();
  expect(requestDeviceDeletion).toHaveBeenCalledWith("fixture", false);
});
it("submits explicit purge policy and keeps failed confirmation available for retry", async () => {
  vi.mocked(requestDeviceDeletion).mockRejectedValueOnce(new Error("Service unavailable"));
  show();
  fireEvent.click(screen.getByRole("button", { name: "Delete device" }));
  fireEvent.click(screen.getByLabelText("Delete history with the device"));
  fireEvent.click(screen.getByRole("button", { name: "Delete device and history" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("Service unavailable");
  expect(requestDeviceDeletion).toHaveBeenCalledWith("fixture", true);
  await waitFor(() =>
    expect(screen.getByRole("button", { name: "Delete device and history" })).toBeEnabled(),
  );
});
