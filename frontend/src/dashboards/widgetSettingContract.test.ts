import { afterEach, expect, it, vi } from "vitest";
import { listWidgetTypes } from "./dashboardQueriesApi";

afterEach(() => vi.unstubAllGlobals());

function respond(type: unknown, section: unknown) {
  const manifest = {
    type: "future-widget",
    capabilities: {
      dataKind: "DOMAIN_EVIDENCE",
      valueTypes: [],
      binding: { modes: ["ALL"] },
      settings: [
        {
          key: "extension",
          type,
          section,
          group: "Extension",
          label: "Extension setting",
          groupKey: "extension.group",
          labelKey: "extension.setting",
        },
      ],
    },
  };
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify([manifest]), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
  return manifest;
}

it.each(["BOOLEAN", "AUTO_BOOLEAN", "TEXT", "SELECT", "FIELD_SET"])(
  "retains independent wire setting type %s and extension metadata",
  async (type) => {
    const expected = respond(type, "APPEARANCE");
    expect(await listWidgetTypes()).toEqual([expected]);
  },
);

it.each(["GENERAL", "APPEARANCE"])("accepts section %s", async (section) => {
  const expected = respond("BOOLEAN", section);
  expect(await listWidgetTypes()).toEqual([expected]);
});

it.each([0, 1, true, null, "0", "UNKNOWN", "boolean"])(
  "rejects malformed type metadata %s at the actual catalogue API boundary",
  async (type) => {
    respond(type, "GENERAL");
    await expect(listWidgetTypes()).rejects.toThrow();
  },
);

it.each([0, 1, true, null, "0", "UNKNOWN", "general"])(
  "rejects malformed section metadata %s at the actual catalogue API boundary",
  async (section) => {
    respond("BOOLEAN", section);
    await expect(listWidgetTypes()).rejects.toThrow();
  },
);
