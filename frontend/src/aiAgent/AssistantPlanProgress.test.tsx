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
