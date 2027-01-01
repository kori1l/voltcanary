import { fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { expect, it, vi } from "vitest";
import type { Device } from "../devices/devicesApi";
import { MaintenanceTimelineGrid } from "./MaintenanceTimeline";

it("creates with the newest handler when the pointer is released outside the timeline", () => {
  const start = new Date("2026-11-02T00:00:00Z"),
    end = new Date("2026-11-03T00:00:00Z");
  const grid = (onCreate: (deviceId: string, start: Date, end: Date) => void) => (
    <MemoryRouter>
      <MaintenanceTimelineGrid
        devices={[{ id: "fridge", name: "Fridge", type: "FRIDGE" } as Device]}
        operations={[]}
        rangeStart={start}
        rangeEnd={end}
        slots={[{ start, end, label: "Mon", subLabel: "2" }]}
        locationById={new Map()}
        typeByCode={new Map()}
        selectedOperationId={null}
        onSelect={vi.fn()}
        onCreate={onCreate}
        onCancel={vi.fn()}
        onFinish={vi.fn()}
        isBusy={false}
      />
    </MemoryRouter>
  );
  const outdated = vi.fn(),
    newest = vi.fn();
  const view = render(grid(outdated));
  fireEvent.mouseDown(screen.getByRole("button", { name: /Fridge/ }));
  view.rerender(grid(newest));
  fireEvent.mouseUp(window);
  expect(outdated).not.toHaveBeenCalled();
  expect(newest).toHaveBeenCalledExactlyOnceWith("fridge", start, end);
});
