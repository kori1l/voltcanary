import { expect, it } from "vitest";
import {
  advertisedReferenceKinds,
  DraftReferenceKind,
  ReferenceResourceKind,
  ReferenceTargetKind,
  parseReferenceSelection,
  referenceSelection,
  referenceTargetSchema,
} from "./nativeReferenceContract";
import { isDeviceResource } from "./NativeDeviceResourcePicker";

const datasetId = "abcdefab-1234-0000-0000-123456789abc";

it("preserves dataset identities and admits all seven resource targets", () => {
  expect(
    referenceTargetSchema.parse({
      kind: ReferenceTargetKind.DATASET,
      datasetId,
    }),
  ).toEqual({ kind: ReferenceTargetKind.DATASET, datasetId });
  expect(
    referenceTargetSchema.safeParse({
      kind: ReferenceTargetKind.DATASET,
      datasetId: datasetId.toUpperCase(),
    }).success,
  ).toBe(false);
  for (const resourceKind of Object.values(ReferenceResourceKind)) {
    const target = { kind: ReferenceTargetKind.RESOURCE, resourceKind };
    expect(referenceTargetSchema.parse(target)).toEqual(target);
    expect(parseReferenceSelection(referenceSelection(target))).toEqual(target);
  }
});
it("keeps self references in draft authoring and rejects foreign wire domains", () => {
  const self = { kind: DraftReferenceKind.SELF };
  expect(parseReferenceSelection(referenceSelection(self))).toEqual(self);
  for (const target of [
    self,
    { kind: "OTHER" },
    { kind: "RESOURCE", resourceKind: "TEAM" },
    { kind: "DATASET", datasetId: "1-1-1-1-1" },
    { kind: "RESOURCE", resourceKind: "DEVICE", datasetId },
  ]) {
    expect(referenceTargetSchema.safeParse(target).success).toBe(false);
  }
  expect(parseReferenceSelection("resource:DEVICE")).toBeUndefined();
  expect(parseReferenceSelection('{"kind":"RESOURCE","resourceKind":"TEAM"}')).toBeUndefined();
  expect(parseReferenceSelection("")).toBeUndefined();
});
it("retains the server advertised subset and order without assuming picker support", () => {
  const collection = (kinds: string[]) => ({
    properties: {
      fields: {
        items: {
          oneOf: [
            {
              properties: {
                type: { const: "REF" },
                target: {
                  oneOf: [
                    { properties: { kind: { const: "DATASET" } } },
                    { properties: { resourceKind: { enum: kinds } } },
                  ],
                },
              },
            },
          ],
        },
      },
    },
  });
  expect(advertisedReferenceKinds(collection(["SPATIAL_FEATURE", "SOURCE"]))).toEqual([
    "SPATIAL_FEATURE",
    "SOURCE",
  ]);
  expect(advertisedReferenceKinds(collection(["TEAM"]))).toEqual([]);
  expect(advertisedReferenceKinds(undefined)).toEqual([]);
  expect(isDeviceResource(ReferenceResourceKind.SOURCE)).toBe(true);
  expect(isDeviceResource(ReferenceResourceKind.SPATIAL_FEATURE)).toBe(false);
  expect(isDeviceResource(ReferenceResourceKind.DEVICE)).toBe(false);
});
