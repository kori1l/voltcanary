import { afterEach, expect, it, vi } from "vitest";
import { t } from "../../i18n";
import { nativeDataApi } from "./nativeDataApi";
import {
  NativeAccessAction,
  NativeRowScopeMode,
  type SharingDefinition,
} from "./nativeSharingContract";
import {
  sharingDefinition,
  sharingReview,
  sharingGrant,
  sharingIds,
  sharingId,
  sharedTable,
  sharedDescription,
  sharingReceipt,
} from "../../test/nativeSharingFixtures";
afterEach(() => vi.unstubAllGlobals());

it.each([
  "DEVICE",
  "SOURCE",
  "LOCATION",
  "VARIABLE",
  "SCHEDULE",
  "OPERATIONAL_FACT",
  "SPATIAL_FEATURE",
])(
  "admits the owning reference vocabulary at the actual shared description API: %s",
  async (resourceKind) => {
    reply({
      ...sharedDescription,
      fields: [
        {
          id: sharingIds.field,
          label: "Link",
          nullable: true,
          type: "REF",
          target: { kind: "RESOURCE", resourceKind },
        },
      ],
    });
    const result = await nativeDataApi.describeShared(sharingIds.workspace, sharedTable);
    expect(result.fields[0].target).toEqual({ kind: "RESOURCE", resourceKind });
  },
);
it.each([
  { kind: "SELF" },
  { kind: "RESOURCE", resourceKind: "TEAM" },
  { kind: "DATASET", datasetId: "1-1-1-1-1" },
])("rejects foreign reference metadata at the actual shared description API", async (target) => {
  reply({
    ...sharedDescription,
    fields: [{ id: sharingIds.field, label: "Link", nullable: true, type: "REF", target }],
  });
  await expect(nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).rejects.toThrow(
    t("nativeSharing.invalidResponse"),
  );
});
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
it.each(["OWNER", "RUNNING", 0, true])(
  "rejects a foreign action from the actual grants API: %s",
  async (action) => {
    reply([
      { ...sharingGrant, policy: { ...sharingDefinition.policy, actions: ["READ", action] } },
    ]);
    await expect(nativeDataApi.grants(sharingIds.dataset)).rejects.toThrow(
      t("nativeSharing.invalidResponse"),
    );
  },
);
it.each(["ACTIVE", "FAILED", 0, true])("rejects a foreign review state: %s", async (status) => {
  reply({ ...sharingReview, status });
  await expect(nativeDataApi.inspectSharing(sharingIds.dataset, sharingIds.review)).rejects.toThrow(
    t("nativeSharing.invalidResponse"),
  );
});
it.each(["PREPARED", "SUCCEEDED", "CANCELLED"])(
  "admits only the owning review lifecycle: %s",
  async (status) => {
    reply({
      ...sharingReview,
      status,
      ...(status === "SUCCEEDED" ? { receipt: sharingReceipt } : {}),
    });
    expect((await nativeDataApi.inspectSharing(sharingIds.dataset, sharingIds.review)).status).toBe(
      status,
    );
  },
);
it("preserves canonical UUID-shaped IDs without imposing a UUID version, and retains restricted scopes", async () => {
  reply(sharedDescription);
  expect(await nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).toEqual(
    sharedDescription,
  );
  reply({
    ...sharedDescription,
    fields: [],
    keysVisible: false,
    keyFieldIds: undefined,
    readyIndexedFields: [],
  });
  expect((await nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).fields).toEqual(
    [],
  );
});
it("rejects fields outside the grant and mismatched response identities", async () => {
  reply({ ...sharedDescription, fields: [{ ...sharedDescription.fields[0], id: sharingId(20) }] });
  await expect(nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).rejects.toThrow();
  reply({ ...sharedDescription, grantId: sharingId(21) });
  await expect(nativeDataApi.describeShared(sharingIds.workspace, sharedTable)).rejects.toThrow();
  reply({ ...sharingReview, reviewId: sharingId(22) });
  await expect(
    nativeDataApi.inspectSharing(sharingIds.dataset, sharingIds.review),
  ).rejects.toThrow();
});
it("rejects inconsistent apply receipts and revocation outcomes", async () => {
  reply({
    ...sharingReview,
    status: "SUCCEEDED",
    receipt: { ...sharingReceipt, datasetId: sharingId(20) },
  });
  await expect(nativeDataApi.applySharing(sharingIds.dataset, sharingReview)).rejects.toThrow();
  reply({ ...sharingReview, status: "SUCCEEDED" });
  await expect(nativeDataApi.applySharing(sharingIds.dataset, sharingReview)).rejects.toThrow();
  reply({
    grantId: sharingIds.grant,
    revision: 1,
    status: "ACTIVE",
    receiptId: sharingIds.receipt,
  });
  await expect(
    nativeDataApi.revokeSharing(sharingIds.dataset, sharingGrant, "revoke"),
  ).rejects.toThrow();
  const revoked = {
    grantId: sharingIds.grant,
    revision: 2,
    status: "REVOKED",
    receiptId: sharingIds.receipt,
  };
  reply(revoked);
  expect(await nativeDataApi.revokeSharing(sharingIds.dataset, sharingGrant, "revoke")).toEqual(
    revoked,
  );
});
it("validates authored policy before transport and preserves valid wire ordering", async () => {
  const fetch = reply(sharingReview);
  const invalid: SharingDefinition = {
    ...sharingDefinition,
    policy: {
      ...sharingDefinition.policy,
      actions: [NativeAccessAction.READ, NativeAccessAction.INSERT],
      rows: { mode: NativeRowScopeMode.IDS, recordIds: [] },
    },
  };
  await expect(async () =>
    nativeDataApi.prepareSharing(sharingIds.dataset, invalid, "request"),
  ).rejects.toThrow(t("nativeSharing.invalidDefinition"));
  expect(fetch).not.toHaveBeenCalled();
  const valid: SharingDefinition = {
    ...sharingDefinition,
    policy: {
      ...sharingDefinition.policy,
      writeFieldIds: [sharingIds.field],
      actions: [NativeAccessAction.UPDATE, NativeAccessAction.READ],
    },
  };
  await nativeDataApi.prepareSharing(sharingIds.dataset, valid, "request");
  const body = JSON.parse(String(fetch.mock.calls[0]?.[1]?.body));
  expect(body.definition).toEqual(valid);
});
it.each(["EVERYTHING", "ACTIVE", 0, true])("rejects a foreign row scope mode: %s", async (mode) => {
  reply({
    ...sharingReview,
    definition: {
      ...sharingDefinition,
      policy: { ...sharingDefinition.policy, rows: { mode, recordIds: [] } },
    },
  });
  await expect(
    nativeDataApi.inspectSharing(sharingIds.dataset, sharingIds.review),
  ).rejects.toThrow();
});

it.each([
  { label: "empty", key: "" },
  { label: "whitespace", key: " " },
  { label: "over the owner limit", key: "x".repeat(161) },
  { label: "NUL", key: "request\0invalid" },
])("rejects invalid preparation keys before transport: $label", async ({ key }) => {
  const transport = reply(sharingReview);
  await expect(async () =>
    nativeDataApi.prepareSharing(sharingIds.dataset, sharingDefinition, key),
  ).rejects.toThrow(t("nativeSharing.invalidDefinition"));
  expect(transport).not.toHaveBeenCalled();
});
it("retains an explicitly empty IDS scope and rejects duplicate or oversized field sets", async () => {
  const definition: SharingDefinition = {
    ...sharingDefinition,
    policy: {
      ...sharingDefinition.policy,
      rows: { mode: "IDS", recordIds: [] },
      actions: ["READ"],
    },
  };
  reply({ ...sharingReview, definition });
  expect(
    (await nativeDataApi.prepareSharing(sharingIds.dataset, definition, "request")).definition,
  ).toEqual(definition);
  for (const fields of [
    [sharingIds.field, sharingIds.field],
    Array.from({ length: 65 }, (_, index) => sharingId(index + 30)),
  ]) {
    reply([{ ...sharingGrant, policy: { ...sharingGrant.policy, readFieldIds: fields } }]);
    await expect(nativeDataApi.grants(sharingIds.dataset)).rejects.toThrow(
      t("nativeSharing.invalidResponse"),
    );
  }
});
it("admits a typed shared table page and rejects a malformed grant identity", async () => {
  const page = { items: [sharedTable], nextAfterGrant: null };
  reply(page);
  expect(await nativeDataApi.sharedTables(sharingIds.workspace, null)).toEqual(page);
  reply({ items: [{ ...sharedTable, grantId: "not-a-grant" }], nextAfterGrant: null });
  await expect(nativeDataApi.sharedTables(sharingIds.workspace, null)).rejects.toThrow(
    t("nativeSharing.invalidResponse"),
  );
});
