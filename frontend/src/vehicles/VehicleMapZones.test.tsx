import { cleanup, render, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { VehicleMap } from "./VehicleMap";

const library = vi.hoisted(() => ({
  centers: [] as [number, number][],
  release: () => {},
}));
vi.mock("maplibre-gl", async () => {
  await new Promise<void>((resolve) => {
    library.release = resolve;
  });
  return {
    setWorkerUrl: vi.fn(),
    NavigationControl: class {},
    Map: class {
      constructor(options: { center: [number, number] }) {
        library.centers.push(options.center);
      }
      addControl() {}
      on() {}
      resize() {}
      remove() {}
    },
  };
});
beforeEach(() => {
  vi.stubGlobal(
    "ResizeObserver",
    class {
      observe() {}
      disconnect() {}
    },
  );
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it("centres on zones that arrive while the map library is still loading", async () => {
  const view = render(<VehicleMap evidence={null} zoneEditing zones={[]} />);
  view.rerender(
    <VehicleMap
      evidence={null}
      zoneEditing
      zones={[{ id: "zone", name: "Depot", latitude: 60, longitude: 24, radiusMetres: 200 }]}
    />,
  );
  await waitFor(() => {
    library.release();
    expect(library.centers).toEqual([[24, 60]]);
  });
});
