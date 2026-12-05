import { afterEach, expect, it, vi } from "vitest";
import { t } from "../../i18n";
import nativeAuthoring from "../../../../backend/common/common-vcl/src/test/resources/native-authoring/native-table-authoring.json";
import { nativeDataApi } from "./nativeDataApi";
import { sharedDescription, sharedTable, sharingIds } from "../../test/nativeSharingFixtures";
import { queryCapabilityFixture } from "../../test/nativeCapabilityFixtures";

const definition = nativeAuthoring.document.spec;
const generation = "00000000-0000-0000-0000-000000000100";
const systemId = "00000000-0000-0000-0000-000000000101";
const current = {
  id: definition.id,
  schemaRevision: definition.revision,
  generation,
  dataVersion: 1,
  schemaDigest: "a".repeat(64),
  accessScopeDigest: "b".repeat(64),
  storageProfile: "native-dense-1",
  liveQueryReady: true,
  historyReady: true,
  readyIndexedFields: definition.storage.indexedFieldIds,
  queryCapabilities: queryCapabilityFixture,
  definition: {
    ...definition,
    generation,
    dataVersion: 1,
    systemFields: { recordIdFieldId: systemId },
  },
};
const historical = {
  definition,
  schemaDigest: current.schemaDigest,
  recordIdFieldId: systemId,
  firstDataVersion: 1,
  lastDataVersion: 2,
  maxQueryCuts: 8,
};
afterEach(() => vi.unstubAllGlobals());
function reply(body: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify(body), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
}
it("admits the complete authoring fixture at current and historical API boundaries", async () => {
  reply(current);
  expect((await nativeDataApi.describe(current.id)).definition.fields).toEqual(definition.fields);
  reply(historical);
  expect((await nativeDataApi.historySchema(current.id, generation)).definition.fields).toEqual(
    definition.fields,
  );
});
it.each(["OTHER", "NULL", "TEAM"])(
  "rejects foreign field types on actual current/shared/history APIs: %s",
  async (type) => {
    const field = { id: definition.fields[0].id, label: "Invalid", nullable: false, type };
    reply({ ...current, definition: { ...current.definition, fields: [field] } });
    await expect(nativeDataApi.describe(current.id)).rejects.toThrow(
      t("nativeFields.invalidResponse"),
    );
    reply({ ...historical, definition: { ...definition, fields: [field] } });
    await expect(nativeDataApi.historySchema(current.id, generation)).rejects.toThrow(
      t("nativeFields.invalidResponse"),
    );
    reply({ ...sharedDescription, fields: [{ ...field, id: sharingIds.field }] });
    await expect(nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).rejects.toThrow();
  },
);
it("rejects mismatched route/head identities, field scopes and history ranges", async () => {
  reply(current);
  await expect(nativeDataApi.describe(generation)).rejects.toThrow();
  for (const body of [
    { ...current, dataVersion: 2 },
    { ...current, definition: { ...current.definition, keyFieldIds: [systemId] } },
    {
      ...current,
      definition: { ...current.definition, fields: [...definition.fields, definition.fields[0]] },
    },
  ]) {
    reply(body);
    await expect(nativeDataApi.describe(current.id)).rejects.toThrow();
  }
  reply({ ...historical, firstDataVersion: 3, lastDataVersion: 2 });
  await expect(nativeDataApi.historySchema(current.id, generation)).rejects.toThrow();
});
it("retains empty shared historical projections without inventing visible fields", async () => {
  reply({
    ...historical,
    definition: {
      ...definition,
      fields: [],
      keyFieldIds: [],
      storage: { ...definition.storage, indexedFieldIds: [] },
    },
  });
  expect(
    (
      await nativeDataApi.historySchema(current.id, generation, undefined, {
        workspace: sharingIds.workspace,
        table: { ...sharedTable, datasetId: current.id },
      })
    ).definition.fields,
  ).toEqual([]);
});
