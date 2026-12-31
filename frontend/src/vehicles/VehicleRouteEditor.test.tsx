import { act, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import i18n, { Language } from "../i18n";
import { VehicleRouteEditor } from "./VehicleRouteEditor";

afterEach(() => act(() => i18n.changeLanguage(Language.English)));

it("translates a route error again when the language changes", async () => {
  render(<VehicleRouteEditor yaml="metrics: {}" onChange={vi.fn()} />);
  const message = "vehicles.vehicleGpsConfigurationIsRequired";
  expect(screen.getByRole("alert")).toHaveTextContent(i18n.t(message));
  await act(() => i18n.changeLanguage(Language.Russian));
  expect(i18n.t(message)).not.toBe(i18n.t(message, { lng: Language.English }));
  expect(screen.getByRole("alert")).toHaveTextContent(i18n.t(message));
});
