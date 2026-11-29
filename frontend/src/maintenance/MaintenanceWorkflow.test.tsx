import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { maintenanceImpact, validMaintenanceInterval } from "./MaintenanceFields";
import { MaintenanceOutcomeEditor } from "./MaintenanceOutcomeEditor";
import { MaintenanceOperation } from "./maintenanceApi";
import { MaintenanceOperationDetailsDrawer } from "./MaintenanceDrawers";
import { matchesMaintenanceSearch } from "./calendarPresentation";
import { MemoryRouter } from "react-router-dom";
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
const operation: MaintenanceOperation = {
  id: "operation",
  accountId: "account",
  title: "Kitchen inspection",
  description: null,
  status: "FINISHED",
  startAt: "2026-10-01T10:00:00Z",
  endAt: "2026-10-01T11:00:00Z",
  suppressAlerts: false,
  excludeFromAnalytics: true,
  excludeFromMl: false,
  cancelledAt: null,
  cancellationReason: null,
  devices: [
    {
      deviceId: "canonical-device",
      deviceName: "Kitchen fridge",
      deviceType: "FRIDGE",
      locationId: null,
      locationName: null,
      windowId: "canonical-window",
      status: "FINISHED",
    },
  ],
  createdBy: null,
  updatedBy: null,
  createdAt: "2026-10-01T09:00:00Z",
  updatedAt: "2026-10-01T11:00:00Z",
  version: 1,
};
describe("maintenance evidence", () => {
  it("finds operation titles and descriptions as well as device identities", () => {
    const device = operation.devices[0];
    expect(matchesMaintenanceSearch(operation, device, "kitchen inspection")).toBe(true);
    expect(
      matchesMaintenanceSearch(
        { ...operation, description: "Seasonal service" },
        device,
        "seasonal",
      ),
    ).toBe(true);
    expect(matchesMaintenanceSearch(operation, device, "fridge")).toBe(true);
    expect(matchesMaintenanceSearch(operation, device, "unrelated")).toBe(false);
  });
  it("closes a saved outcome without a discard warning and protects subsequent edits", async () => {
    vi.spyOn(globalThis, "fetch").mockImplementation(async (_input, init) => {
      if (init?.method === "POST") {
        return new Response(JSON.stringify({ ...JSON.parse(init.body as string), id: "saved" }), {
          status: 200,
        });
      }
      return new Response("[]", { status: 200 });
    });
    const close = vi.fn();
    render(
      <MemoryRouter>
        <MaintenanceOperationDetailsDrawer
          operation={operation}
          onClose={close}
          onEdit={vi.fn()}
          onCancel={vi.fn()}
          onFinish={vi.fn()}
          onOutcomeSaved={vi.fn()}
          isBusy={false}
        />
      </MemoryRouter>,
    );
    await userEvent.type(screen.getByLabelText("Technician notes"), "Saved inspection");
    await userEvent.click(screen.getByRole("button", { name: "Record outcome" }));
    await screen.findByText("Saved inspection", { selector: "p" });
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(close).toHaveBeenCalledOnce();
    expect(screen.queryByText("You have unsaved changes. Discard them?")).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Technician notes"), " revised");
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(screen.getByText("You have unsaved changes. Discard them?")).toBeInTheDocument();
    expect(close).toHaveBeenCalledOnce();
  });
  it("retains the unsaved outcome guard when recording fails", async () => {
    vi.spyOn(globalThis, "fetch").mockImplementation(async (_input, init) =>
      init?.method === "POST"
        ? new Response("{}", { status: 503 })
        : new Response("[]", { status: 200 }),
    );
    const close = vi.fn();
    render(
      <MemoryRouter>
        <MaintenanceOperationDetailsDrawer
          operation={operation}
          onClose={close}
          onEdit={vi.fn()}
          onCancel={vi.fn()}
          onFinish={vi.fn()}
          onOutcomeSaved={vi.fn()}
          isBusy={false}
        />
      </MemoryRouter>,
    );
    await userEvent.type(screen.getByLabelText("Technician notes"), "Keep this evidence");
    await userEvent.click(screen.getByRole("button", { name: "Record outcome" }));
    await screen.findByRole("alert");
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(screen.getByText("You have unsaved changes. Discard them?")).toBeInTheDocument();
    expect(close).not.toHaveBeenCalled();
  });
  it("validates intervals and describes each exclusion independently", () => {
    expect(validMaintenanceInterval("2026-10-01T11:00", "2026-10-01T10:00")).toBe(false);
    expect(validMaintenanceInterval("2026-10-01T10:00", "2026-10-01T11:00")).toBe(true);
    expect(maintenanceImpact(operation)).toContain(
      "Alerts remain enabled; samples excluded from analytics; samples included in ML",
    );
  });
  it("clears hidden failure fields from normal outcomes and uses canonical device/window IDs", async () => {
    const calls: RequestInit[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation(async (_input, init) => {
      if (init?.method === "POST") {
        calls.push(init);
        return new Response(JSON.stringify({ ...JSON.parse(init.body as string), id: "saved" }), {
          status: 200,
        });
      }
      return new Response("[]", { status: 200 });
    });
    render(<MaintenanceOutcomeEditor operation={operation} onSaved={vi.fn()} />);
    await userEvent.selectOptions(screen.getByLabelText("Outcome"), "CONFIRMED_FAILURE");
    await userEvent.type(screen.getByLabelText("Failure mode"), "Compressor stall");
    await userEvent.selectOptions(screen.getByLabelText("Outcome"), "INSPECTION_NORMAL");
    await userEvent.type(screen.getByLabelText("Technician notes"), "Inspection passed");
    await userEvent.click(screen.getByRole("button", { name: "Record outcome" }));
    expect(await screen.findByText("Inspection passed", { selector: "p" })).toBeInTheDocument();
    expect(JSON.parse(calls[0].body as string)).toMatchObject({
      deviceId: "canonical-device",
      maintenanceWindowId: "canonical-window",
      outcomeType: "INSPECTION_NORMAL",
      failureMode: null,
      component: null,
      severity: null,
      source: "OPERATOR",
    });
  });
});
