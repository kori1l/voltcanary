import { act, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it } from "vitest";
import i18n from "../i18n";
import { TestLanguage } from "../test/languages";
import { DeviceRoomBoard } from "./DeviceRoomBoard";
import type { Device } from "./devicesApi";
import type { useInventoryEvidence } from "./useInventoryEvidence";

afterEach(() => act(() => i18n.changeLanguage(TestLanguage.English)));

const device = (id: string, locationId: string | null) =>
  ({ id, name: id, type: "FRIDGE", status: "ACTIVE", locationId }) as Device;

it("translates the names of groups without a known room when the language changes", async () => {
  const devices = [device("free", null), device("moved", "removed-room")];
  render(
    <MemoryRouter>
      <DeviceRoomBoard
        devices={devices}
        locations={[]}
        locationById={new Map()}
        typeByCode={new Map()}
        evidence={
          {
            latestByDevice: {},
            riskByDevice: {},
            telemetry: {},
            risk: {},
          } as unknown as ReturnType<typeof useInventoryEvidence>
        }
      />
    </MemoryRouter>,
  );
  const names = () => screen.getAllByRole("heading", { level: 2 }).map((item) => item.textContent);
  const english = names();
  expect(new Set(english)).toEqual(new Set(["No location", "Unknown location"]));
  await act(() => i18n.changeLanguage(TestLanguage.Russian));
  expect(new Set(names())).toEqual(
    new Set([i18n.t("features.noLocation"), i18n.t("maintenance.unknownLocation")]),
  );
  expect(names()).not.toEqual(english);
});
