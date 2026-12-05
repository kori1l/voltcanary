import { afterEach, expect, it, vi } from "vitest";
import { nativeDataApi } from "./nativeDataApi";
import { filterMethods, nativeQueryCapabilitiesSchema } from "./nativeCapabilityContract";
import {
  datasetCapabilityFixture,
  queryCapabilityFixture,
} from "../../test/nativeCapabilityFixtures";
import { sharedDescription, sharedTable, sharingIds } from "../../test/nativeSharingFixtures";

afterEach(() => vi.unstubAllGlobals());
function reply(value: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify(value), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
}
it("admits the owning action vocabulary and pins the actual capability route", async () => {
  reply(datasetCapabilityFixture);
  expect(await nativeDataApi.capabilities(sharingIds.dataset)).toEqual(datasetCapabilityFixture);
  await expect(nativeDataApi.capabilities(sharingIds.workspace)).rejects.toThrow();
});
it.each([
  { actions: ["READ"] },
  { actions: ["QUERY", "QUERY"] },
  { sourceMode: "OTHER" },
  { profile: "other-profile" },
  { unavailableReasons: { OWNER: "Unavailable" } },
  { actions: ["QUERY"], unavailableReasons: { QUERY: "Unavailable" } },
])(
  "rejects foreign or contradictory operation metadata through the actual API: %o",
  async (patch) => {
    reply({ ...datasetCapabilityFixture, ...patch });
    await expect(nativeDataApi.capabilities(sharingIds.dataset)).rejects.toThrow();
  },
);
it.each(["add", "text_prefix", "inside", "RUNNING"])(
  "rejects non-pushdown methods in shared query capabilities: %s",
  async (method) => {
    reply({
      ...sharedDescription,
      queryCapabilities: { ...queryCapabilityFixture, methods: [method] },
    });
    await expect(nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).rejects.toThrow();
  },
);
it("keeps ordered, equality-only and reference-constant restrictions distinct", () => {
  expect(nativeQueryCapabilitiesSchema.parse(queryCapabilityFixture)).toEqual(
    queryCapabilityFixture,
  );
  expect(filterMethods("DECIMAL", queryCapabilityFixture)).toEqual([
    "eq",
    "ne",
    "lt",
    "le",
    "gt",
    "ge",
    "is_null",
  ]);
  expect(filterMethods("BOOLEAN", queryCapabilityFixture)).toEqual(["eq", "ne", "is_null"]);
  expect(filterMethods("TEXT", queryCapabilityFixture)).toEqual(["eq", "ne", "is_null"]);
  expect(filterMethods("REF", queryCapabilityFixture)).toEqual(["is_null"]);
  expect(filterMethods("POINT", queryCapabilityFixture)).toEqual([]);
  expect(
    nativeQueryCapabilitiesSchema.safeParse({ ...queryCapabilityFixture, referenceConstants: true })
      .success,
  ).toBe(false);
  expect(
    nativeQueryCapabilitiesSchema.safeParse({
      ...queryCapabilityFixture,
      predicateFieldTypes: ["POINT"],
    }).success,
  ).toBe(false);
});
