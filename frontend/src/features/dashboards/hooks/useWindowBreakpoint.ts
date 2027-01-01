import { useEffect, useState } from "react";
import type { Breakpoint } from "../../../dashboards/dashboardsApi";

const DESKTOP_MIN_WIDTH_PX = 1200;
const TABLET_MIN_WIDTH_PX = 768;

function windowBreakpoint(): Breakpoint {
  if (window.innerWidth >= DESKTOP_MIN_WIDTH_PX) return "desktop";
  return window.innerWidth >= TABLET_MIN_WIDTH_PX ? "tablet" : "mobile";
}

/** The edited breakpoint. It follows the window until the user selects another one. */
export function useWindowBreakpoint() {
  const [breakpoint, setBreakpoint] = useState<Breakpoint>(windowBreakpoint);
  useEffect(() => {
    const responsive = () => setBreakpoint(windowBreakpoint());
    window.addEventListener("resize", responsive);
    return () => window.removeEventListener("resize", responsive);
  }, []);
  return [breakpoint, setBreakpoint] as const;
}
