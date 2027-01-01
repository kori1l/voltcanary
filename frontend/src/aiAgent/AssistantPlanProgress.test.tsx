import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { AssistantPlanProgress } from "./AssistantPlanProgress";
import type { OrchestrationProgress } from "./conversationApi";
import { MemoryRouter } from "react-router-dom";

it("offers an owned device link without offering preparation retry", () => {
  const deviceId = "03713728-bb99-4f7c-abf6-0a102863fc16";
  const plan: OrchestrationProgress = {
    version: "assistant-v2",
    planId: "plan",
    revision: 3,
    status: "PAUSED",
    steps: [
      {
        stepId: "device",
        intentId: "CREATE_DEVICE",
        status: "WAITING_INPUT",
        dependsOn: [],
        existingDevices: [{ deviceId, name: "Existing bus" }],
      },
    ],
  };
  render(
    <MemoryRouter>
      <AssistantPlanProgress plan={plan} busy={false} onControl={vi.fn()} />
    </MemoryRouter>,
  );
  expect(screen.getByRole("link", { name: "Open Existing bus" }).getAttribute("href")).toBe(
    `/devices/${deviceId}`,
  );
  expect(screen.queryByRole("button", { name: "Allow preparation retry" })).toBeNull();
});

it("offers receipt reconciliation separately from preparing a failed step again", () => {
  const onControl = vi.fn();
  const plan: OrchestrationProgress = {
    version: "assistant-v2",
    planId: "plan",
    revision: 3,
    status: "ACTIVE",
    steps: [
      { stepId: "device", intentId: "CREATE_DEVICE", status: "SUCCEEDED", dependsOn: [] },
      {
        stepId: "source",
        intentId: "CREATE_DATA_SOURCE",
        status: "UNKNOWN",
        dependsOn: ["device"],
      },
      {
        stepId: "dashboard",
        intentId: "CREATE_DASHBOARD",
        status: "FAILED",
        dependsOn: ["source"],
      },
    ],
  };
  const { rerender } = render(
    <AssistantPlanProgress plan={plan} busy={false} onControl={onControl} />,
  );
  fireEvent.click(screen.getByRole("button", { name: "Check execution result" }));
  expect(onControl).toHaveBeenLastCalledWith("RETRY", "source");
  fireEvent.click(screen.getByRole("button", { name: "Allow preparation retry" }));
  expect(onControl).toHaveBeenLastCalledWith("RETRY", "dashboard");
  rerender(
    <AssistantPlanProgress
      plan={{ ...plan, status: "CANCELLED" }}
      busy={false}
      onControl={onControl}
    />,
  );
  expect(screen.queryByRole("button", { name: "Allow preparation retry" })).toBeNull();
  expect(screen.getByRole("button", { name: "Check execution result" })).toBeTruthy();
});

it("offers a receipt check for an interrupted step only when no request is running", () => {
  const onControl = vi.fn();
  const plan: OrchestrationProgress = {
    version: "assistant-v2",
    planId: "plan",
    revision: 5,
    status: "ACTIVE",
    steps: [{ stepId: "device", intentId: "CREATE_DEVICE", status: "EXECUTING", dependsOn: [] }],
  };
  const { rerender } = render(<AssistantPlanProgress plan={plan} busy onControl={onControl} />);
  expect(screen.queryByRole("button", { name: "Check execution result" })).toBeNull();
  rerender(<AssistantPlanProgress plan={plan} busy={false} onControl={onControl} />);
  fireEvent.click(screen.getByRole("button", { name: "Check execution result" }));
  expect(onControl).toHaveBeenLastCalledWith("RETRY", "device");
});

it("explains an expired plan without offering controls the server rejects", () => {
  const plan: OrchestrationProgress = {
    version: "assistant-v2",
    planId: "plan",
    revision: 5,
    status: "EXPIRED",
    steps: [
      { stepId: "device", intentId: "CREATE_DEVICE", status: "SUCCEEDED", dependsOn: [] },
      { stepId: "source", intentId: "CREATE_DATA_SOURCE", status: "EXECUTING", dependsOn: [] },
      { stepId: "dashboard", intentId: "CREATE_DASHBOARD", status: "READY", dependsOn: [] },
    ],
  };
  render(
    <AssistantPlanProgress plan={plan} busy={false} onControl={vi.fn()} onContinue={vi.fn()} />,
  );
  expect(screen.queryAllByRole("button")).toHaveLength(0);
  expect(screen.getByText(/Start a new plan for further work/)).toBeTruthy();
  expect(screen.getByText(/Not completed, the plan expired/).textContent).toContain("dashboard");
  expect(screen.queryByText(/Ready for preparation/)).toBeNull();
  expect(screen.getByText(/Succeeded/)).toBeTruthy();
});
