import { act, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../i18n";
import { TestLanguage } from "../test/languages";
import { VehicleRouteEditor } from "./VehicleRouteEditor";

afterEach(() => act(() => i18n.changeLanguage(TestLanguage.English)));

it("translates a route error again when the language changes", async () => {
  render(<VehicleRouteEditor yaml="metrics: {}" onChange={vi.fn()} />);
  const message = "vehicles.vehicleGpsConfigurationIsRequired";
  expect(screen.getByRole("alert")).toHaveTextContent(i18n.t(message));
  await act(() => i18n.changeLanguage(TestLanguage.Russian));
  expect(i18n.t(message)).not.toBe(i18n.t(message, { lng: TestLanguage.English }));
  expect(screen.getByRole("alert")).toHaveTextContent(i18n.t(message));
});
