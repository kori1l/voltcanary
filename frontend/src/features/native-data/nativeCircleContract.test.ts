import { afterEach, expect, it, vi } from "vitest";
import {
  circleDraftSchema,
  circleGeometryInputSchema,
  circleDependencySchema,
} from "./nativeCircleContract";
import { listCircles, readCircle, readCircleDependencies, saveCircle } from "./nativeCircleApi";
import {
  circleIds,
  circleRevisionFixture,
  circleImpactFixture,
} from "../../test/nativeCircleFixtures";

afterEach(() => vi.unstubAllGlobals());
const signal = () => new AbortController().signal;
function reply(body: unknown) {
  const transport = vi.fn<typeof fetch>(
    async () =>
      new Response(JSON.stringify(body), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
  );
  vi.stubGlobal("fetch", transport);
  return transport;
}
it("validates exact radius boundaries and normalizes the reviewed geometry", () => {
  const point = { longitude: "24", latitude: "60" };
  expect(
    circleDraftSchema.parse({ point, radiusMetres: "20100000.000000000000" }).radiusMetres,
  ).toBe("20100000");
  expect(
    circleDraftSchema.safeParse({ point, radiusMetres: "20100000.000000000001" }).success,
  ).toBe(false);
  expect(circleDraftSchema.parse({ point, radiusMetres: "0.000000000001" }).radiusMetres).toBe(
    "0.000000000001",
  );
  for (const radiusMetres of ["0", "-1", "1e3", "01", "0.0000000000001"])
    expect(circleDraftSchema.safeParse({ point, radiusMetres }).success).toBe(false);
  expect(
    circleDraftSchema.safeParse({ point: { longitude: "", latitude: "0" }, radiusMetres: "1" })
      .success,
  ).toBe(false);
  expect(
    circleGeometryInputSchema.safeParse({ longitude: 181, latitude: 0, radiusMetres: "1" }).success,
  ).toBe(false);
});
it("keeps staged revision zero and rejects unknown dependency domains/states", () => {
  const dependency = circleImpactFixture.dependencies[0];
  expect(
    circleDependencySchema.safeParse({ ...dependency, state: "STAGED", revision: "0" }).success,
  ).toBe(true);
  expect(circleDependencySchema.safeParse({ ...dependency, state: "PAUSED" }).success).toBe(false);
  expect(circleDependencySchema.safeParse({ ...dependency, kind: "DASHBOARD" }).success).toBe(
    false,
  );
  expect(circleDependencySchema.safeParse({ ...dependency, revision: "-1" }).success).toBe(false);
});
it("admits owner replies and pins actual read/dependency routes", async () => {
  reply(circleRevisionFixture);
  expect(await readCircle(circleIds.circle, 1, signal())).toEqual(circleRevisionFixture);
  await expect(readCircle(circleIds.rule, 1, signal())).rejects.toThrow();
  await expect(readCircle(circleIds.circle, 2, signal())).rejects.toThrow();
  reply(circleImpactFixture);
  expect(await readCircleDependencies(circleIds.circle, 1, signal())).toEqual(circleImpactFixture);
  reply({ ...circleImpactFixture, complete: false });
  await expect(readCircleDependencies(circleIds.circle, 1, signal())).rejects.toThrow();
  reply({
    ...circleImpactFixture,
    dependencies: [{ ...circleImpactFixture.dependencies[0], state: "PAUSED" }],
  });
  await expect(readCircleDependencies(circleIds.circle, 1, signal())).rejects.toThrow();
});
it("seals normalized writes and rejects mismatched stored geometry without changing the request", async () => {
  const saved = { ...circleRevisionFixture, revision: 2 };
  const transport = reply(saved);
  expect(
    await saveCircle(circleIds.circle, 1, { ...saved.geometry, radiusMetres: "100.000" }, signal()),
  ).toEqual(saved);
  const request = JSON.parse(String(transport.mock.calls[0][1]?.body));
  expect(request).toEqual({ expectedRevision: 1, geometry: saved.geometry });
  reply({ ...saved, geometry: { ...saved.geometry, radiusMetres: "101" } });
  await expect(saveCircle(circleIds.circle, 1, saved.geometry, signal())).rejects.toThrow();
  const noWrite = reply(saved);
  expect(() => saveCircle(circleIds.circle, 128, saved.geometry, signal())).toThrow();
  expect(noWrite).not.toHaveBeenCalled();
});
it("checks page identity, head cardinality and continuation cursor", async () => {
  reply({ items: [circleRevisionFixture], nextAfter: null });
  expect((await listCircles(null, signal())).items).toEqual([circleRevisionFixture]);
  reply({ items: [circleRevisionFixture, circleRevisionFixture], nextAfter: null });
  await expect(listCircles(null, signal())).rejects.toThrow();
  reply({ items: [circleRevisionFixture], nextAfter: circleIds.circle });
  await expect(listCircles(null, signal())).rejects.toThrow();
});
