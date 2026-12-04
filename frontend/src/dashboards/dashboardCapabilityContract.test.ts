import { afterEach, expect, it, vi } from "vitest";
import { dashboardCapabilities } from "../features/dashboards/model/dashboardCapabilitiesApi";
import { listWidgetTypes } from "./dashboardQueriesApi";

afterEach(() => vi.unstubAllGlobals());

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

function resolution(family: unknown, purpose: unknown, readiness: unknown) {
  return {
    descriptorVersion: 1,
    snapshotId: "snapshot",
    diagnostics: [],
    choices: [
      {
        choiceId: "choice",
        deviceId: "device",
        sourceId: null,
        externalSourceId: null,
        family,
        key: "power",
        label: "Power",
        valueType: "number",
        unit: "W",
        currentStatus: "UNKNOWN",
        sourceFreshness: "UNKNOWN",
        historyStatus: "UNKNOWN",
        views: [
          {
            widgetType: "future-widget",
            typeVersion: 1,
            purpose,
            readiness,
            visualizations: ["line"],
            reducers: [],
            requirements: [],
          },
        ],
      },
    ],
  };
}

it.each(["REGISTERED_NUMERIC_METRIC", "RECORDED_VEHICLE_FIELD", "DOMAIN_EVIDENCE"])(
  "keeps selectable family %s and open widget metadata",
  async (family) => {
    const expected = resolution(family, "CURRENT", "COMPATIBLE");
    respond(expected);
    expect(await dashboardCapabilities(["device"])).toEqual(expected);
  },
);

it.each(["CURRENT", "HISTORY", "MAP", "DOMAIN"])("keeps view purpose %s", async (purpose) => {
  const expected = resolution("REGISTERED_NUMERIC_METRIC", purpose, "COMPATIBLE");
  respond(expected);
  expect(await dashboardCapabilities(["device"])).toEqual(expected);
});

it.each(["COMPATIBLE", "REQUIRES_CONFIGURATION"])("keeps readiness %s", async (readiness) => {
  const expected = resolution("DOMAIN_EVIDENCE", "DOMAIN", readiness);
  respond(expected);
  expect(await dashboardCapabilities(["device"])).toEqual(expected);
});

it.each([0, 1, true, null, "0", "UNKNOWN"])(
  "rejects malformed closed capability values %s at the API boundary",
  async (value) => {
    for (const field of ["family", "purpose", "readiness"]) {
      const response = resolution("REGISTERED_NUMERIC_METRIC", "CURRENT", "COMPATIBLE");
      if (field === "family") response.choices[0].family = value;
      else response.choices[0].views[0][field === "purpose" ? "purpose" : "readiness"] = value;
      respond(response);
      await expect(dashboardCapabilities(["device"])).rejects.toThrow();
    }
  },
);

it("does not admit descriptor-only operator text as a data choice", async () => {
  respond(resolution("OPERATOR_TEXT", "CURRENT", "COMPATIBLE"));
  await expect(dashboardCapabilities(["device"])).rejects.toThrow();
});

it.each([0, true, null, "0", "CONFIRMED", "AVAILABLE"])(
  "rejects malformed or unproven observation metadata %s",
  async (value) => {
    for (const field of ["currentStatus", "sourceFreshness", "historyStatus"]) {
      const response = resolution("REGISTERED_NUMERIC_METRIC", "CURRENT", "COMPATIBLE");
      Object.assign(response.choices[0], { [field]: value });
      respond(response);
      await expect(dashboardCapabilities(["device"])).rejects.toThrow();
    }
  },
);

it.each([
  "REGISTERED_NUMERIC_METRIC",
  "RECORDED_VEHICLE_FIELD",
  "DOMAIN_EVIDENCE",
  "OPERATOR_TEXT",
])("keeps descriptor kind %s distinct from choice admission", async (dataKind) => {
  const expected = [
    {
      type: "future-widget",
      capabilities: {
        dataKind,
        valueTypes: [],
        visualizationValueTypes: {},
        binding: { modes: ["ALL"] },
        settings: [],
      },
    },
  ];
  respond(expected);
  expect(await listWidgetTypes()).toEqual(expected);
});
