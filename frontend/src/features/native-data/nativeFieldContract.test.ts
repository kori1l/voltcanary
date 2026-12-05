import { expect, it } from "vitest";
import nativeAuthoring from "../../../../backend/common/common-vcl/src/test/resources/native-authoring/native-table-authoring.json";
import {
  advertisedCreationTypes,
  nativeFieldSchema,
  NativeFieldKind,
  nativeFieldLimits,
} from "./nativeFieldContract";

const id = "00000000-0000-0000-0000-000000000001";
it("admits every field in the independent eleven-type authoring fixture", () => {
  const fields = nativeAuthoring.document.spec.fields.map((field) =>
    nativeFieldSchema.parse(field),
  );
  expect(new Set(fields.map((field) => field.type))).toEqual(
    new Set(Object.values(NativeFieldKind)),
  );
  expect(fields).toEqual(nativeAuthoring.document.spec.fields);
});
it.each([
  { type: "NULL" },
  { type: "TEAM" },
  { type: "REF" },
  { type: "BOOLEAN", target: { kind: "RESOURCE", resourceKind: "DEVICE" } },
  { type: "INT64" },
  { type: "TEXT", maxLength: 0 },
  { type: "DECIMAL", unit: "1", precision: 2, scale: 3 },
  { type: "ENUM", values: ["a", "a"] },
])("rejects foreign types and incoherent variant metadata: %o", (field) => {
  expect(
    nativeFieldSchema.safeParse({ id, label: "Value", nullable: true, ...field }).success,
  ).toBe(false);
});
it("counts Unicode code points and preserves supported canonical GUID shape", () => {
  const field = {
    id,
    label: "\u{1f600}".repeat(nativeFieldLimits.labelCharacters),
    nullable: false,
    type: "TEXT",
    maxLength: 120,
  };
  expect(nativeFieldSchema.safeParse(field).success).toBe(true);
  expect(nativeFieldSchema.safeParse({ ...field, label: field.label + "x" }).success).toBe(false);
});
it("offers only advertised editor kinds while ignoring non-editor literal variants", () => {
  expect(
    advertisedCreationTypes({
      oneOf: [
        { properties: { type: { const: "NULL" } } },
        { properties: { type: { const: "REF" } } },
        { properties: { type: { const: "OTHER" } } },
        { properties: { type: { const: "TEXT" } } },
      ],
    }),
  ).toEqual(["TEXT", "REF"]);
});
