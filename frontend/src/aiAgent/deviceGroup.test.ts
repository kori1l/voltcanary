import { describe, expect, it } from "vitest";
import { isDeviceGroup, isSourceSetupStatus } from "./deviceGroup";
import type { AgentAction } from "./aiAgentApi";

function device(parameters: Record<string, unknown> = {}): AgentAction {
  return {
    id: crypto.randomUUID(),
    tool: "CREATE_DEVICE",
    title: "Room",
    description: "",
    requiresConfirmation: true,
    parameters,
  };
}

describe("device group review", () => {
  it("covers several devices and one device with its own source", () => {
    expect(isDeviceGroup([device(), device()])).toBe(true);
    expect(isDeviceGroup([device({ source: {} })])).toBe(true);
    expect(isDeviceGroup([device()])).toBe(false);
    expect(isDeviceGroup([])).toBe(false);
    expect(isDeviceGroup([device(), { ...device(), tool: "CREATE_DASHBOARD" }])).toBe(false);
  });

  it("recognizes only known source states", () => {
    expect(isSourceSetupStatus("SOURCE_REJECTED")).toBe(true);
    expect(isSourceSetupStatus("toString")).toBe(false);
  });
});
