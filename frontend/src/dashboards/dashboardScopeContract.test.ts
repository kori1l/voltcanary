import { afterEach, expect, it, vi } from "vitest";
import { getDashboard, getDashboardDraft } from "./dashboardsApi";
import { listWidgetTypes } from "./dashboardQueriesApi";

afterEach(() => vi.unstubAllGlobals());

function definition(mode: unknown) {
  return {
    schemaVersion: 1,
    name: "Scope contract",
    description: "",
    defaultContext: { scope: { mode }, time: { mode: "RELATIVE", preset: "LAST_24_HOURS" } },
    widgets: [
      {
        id: "count",
        type: "fleet-count",
        typeVersion: 1,
        title: "Count",
        binding: { mode },
        query: {},
        presentation: {},
        navigation: {},
        payload: {},
      },
    ],
    sections: [],
    layouts: { desktop: [], tablet: [], mobile: [] },
  };
}
function respond(value: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify(value), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
}

it.each([0, 1, true, "0", "RELATIVE", "PERIODIC", "UNKNOWN"])(
  "rejects invalid scope mode %s in view definitions and author drafts",
  async (mode) => {
    const invalidDefinition = definition(mode);
    respond({ permissions: ["view"], definition: invalidDefinition });
    await expect(getDashboard("dashboard")).rejects.toThrow();
    respond({ dashboardId: "dashboard", definition: invalidDefinition });
    await expect(getDashboardDraft("dashboard")).rejects.toThrow();
  },
);

it("retains null/default scope modes and independent time modes without rewriting definitions", async () => {
  const original = definition(null);
  respond({ permissions: ["view"], definition: original });
  expect((await getDashboard("dashboard")).definition).toEqual(original);
  const current = definition("DYNAMIC");
  respond({ dashboardId: "dashboard", definition: current });
  expect((await getDashboardDraft("dashboard")).definition).toEqual(current);
});

it.each([0, true, "RELATIVE", "UNKNOWN"])(
  "rejects an invalid manifest binding mode %s",
  async (mode) => {
    respond([{ type: "fleet-count", capabilities: { binding: { modes: ["ALL", mode] } } }]);
    await expect(listWidgetTypes()).rejects.toThrow();
  },
);
