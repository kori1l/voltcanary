import { useEffect, useRef } from "react";
import { act, render } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { createTransportMarker } from "./transportMarker";

it("releases a map glyph when its React parent unmounts without a nested-root warning", async () => {
  const errors = vi.spyOn(console, "error").mockImplementation(() => {});
  let marker: ReturnType<typeof createTransportMarker>;
  function MapHost() {
    const host = useRef<HTMLDivElement>(null);
    useEffect(() => {
      marker = createTransportMarker("tram");
      host.current!.append(marker.element);
      return () => marker.dispose();
    }, []);
    return <div ref={host} />;
  }
  try {
    const view = render(<MapHost />);
    await act(async () => {});
    expect(marker!.element.querySelector("svg")).not.toBeNull();
    await act(async () => {
      view.unmount();
      marker!.dispose();
    });
    expect(marker!.element.querySelector("svg")).toBeNull();
    expect(errors.mock.calls.flat().join(" ")).not.toContain("synchronously unmount a root");
  } finally {
    errors.mockRestore();
  }
});
