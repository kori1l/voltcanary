import { expect, it } from "vitest";
import {
  nativeLiteralSchema,
  nativeRecordVersionSchema,
  nativeIntervalSchema,
} from "./nativeLiteralContract";
import { literalFromCell, nativeCellDraftSchema, NativeCellMode } from "./nativeCellDraft";
import { displayLiteral } from "./nativeDocuments";
import i18n from "../../i18n";

const id = "abcdefab-1234-0000-0000-123456789abc";
const samples = [
  { type: "BOOLEAN", value: true },
  { type: "INT64", value: "9223372036854775807", unit: "1" },
  { type: "DURATION", value: "-9223372036854775808" },
  { type: "DECIMAL", value: "99999999999999999999999999.123456789012", unit: "V" },
  { type: "TEXT", value: "" },
  { type: "ENUM", value: "Ready" },
  { type: "DATE", value: "2024-02-29" },
  { type: "INSTANT", value: "2026-12-05T01:02:03.123456Z" },
  { type: "REF", value: id },
  { type: "POINT", value: { longitude: -180, latitude: 90 } },
  { type: "INTERVAL", value: { start: "2026-12-05T01:02:03.123456Z", end: null } },
  { type: "NULL", value: null },
];
it.each(samples)("admits the owning exact literal shape: $type", (sample) => {
  expect(nativeLiteralSchema.parse(sample)).toEqual(sample);
});
it.each([
  { type: "OTHER", value: "x" },
  { type: "BOOLEAN", value: "true" },
  { type: "TEXT", value: 1 },
  { type: "INT64", value: 9007199254740992 },
  { type: "INT64", value: "9223372036854775808" },
  { type: "DURATION", value: "-9223372036854775809" },
  { type: "INT64", value: "-0" },
  { type: "DECIMAL", value: "99999999999999999999999999999999999999.1" },
  { type: "DECIMAL", value: "0.1234567890123" },
  { type: "DECIMAL", value: "1e3" },
  { type: "DATE", value: "2025-02-29" },
  { type: "DATE", value: "0000-01-01" },
  { type: "INSTANT", value: "2026-12-05T01:02:03.1234567Z" },
  { type: "INSTANT", value: "2026-12-05T01:02:03+01:00" },
  { type: "REF", value: "1-1-1-1-1" },
  { type: "POINT", value: { longitude: 181, latitude: 0 } },
  { type: "POINT", value: { longitude: 0, latitude: Number.NaN } },
  { type: "NULL", value: "null" },
  { type: "TEXT", value: "x", unit: "1" },
])("rejects coercion, foreign types and out-of-range values: %o", (sample) => {
  expect(nativeLiteralSchema.safeParse(sample).success).toBe(false);
});
it("compares interval endpoints at microsecond precision without Date rounding", () => {
  const start = "2026-12-05T01:02:03.123456Z";
  expect(
    nativeIntervalSchema.safeParse({ start, end: "2026-12-05T01:02:03.123455Z" }).success,
  ).toBe(false);
  expect(
    nativeIntervalSchema.safeParse({ start, end: "2026-12-05T01:02:03.123457Z" }).success,
  ).toBe(true);
  expect(
    nativeIntervalSchema.safeParse({
      start: "2026-12-05T01:02:03Z",
      end: "2026-12-05T01:02:03.000000Z",
    }).success,
  ).toBe(true);
});
it("retains exact positive record versions", () => {
  expect(nativeRecordVersionSchema.parse("9223372036854775807")).toBe("9223372036854775807");
  for (const value of ["0", "-1", "9223372036854775808", "01"])
    expect(nativeRecordVersionSchema.safeParse(value).success).toBe(false);
});
it("keeps edit modes independent and validates declared field values before authoring", () => {
  const text = { id, label: "Name", type: "TEXT" as const, nullable: true, maxLength: 3 };
  expect(nativeCellDraftSchema.safeParse({ mode: "BOOLEAN", value: "true" }).success).toBe(false);
  expect(() => literalFromCell(text, { mode: NativeCellMode.UNCHANGED, value: "x" })).toThrow();
  expect(() =>
    literalFromCell({ ...text, nullable: false }, { mode: NativeCellMode.NULL, value: "" }),
  ).toThrow();
  expect(() => literalFromCell(text, { mode: NativeCellMode.VALUE, value: "long" })).toThrow();
  expect(() =>
    literalFromCell(
      { id, label: "Choice", type: "ENUM", nullable: true, values: ["Ready"] },
      { mode: NativeCellMode.VALUE, value: "Other" },
    ),
  ).toThrow();
  expect(
    literalFromCell(
      { id, label: "Link", type: "REF", nullable: true },
      { mode: NativeCellMode.VALUE, value: id.toUpperCase() },
    ),
  ).toEqual({ type: "REF", value: id });
  expect(() =>
    literalFromCell(
      { id, label: "Amount", type: "DECIMAL", nullable: true, unit: "1", precision: 2, scale: 2 },
      { mode: NativeCellMode.VALUE, value: "1" },
    ),
  ).toThrow();
  expect(() =>
    literalFromCell(
      { id, label: "Point", type: "POINT", nullable: true },
      { mode: NativeCellMode.VALUE, value: "", secondary: "0" },
    ),
  ).toThrow();
});
it.each(["en", "ru"])(
  "localizes typed presentation without changing exact values in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    expect(displayLiteral({ type: "BOOLEAN", value: true })).toBe(i18n.t("features.true"));
    expect(displayLiteral({ type: "INT64", value: "9223372036854775807" })).toBe(
      "9223372036854775807",
    );
    expect(displayLiteral({ type: "DURATION", value: "7" })).toBe(
      i18n.t("nativeValues.microseconds", { value: "7" }),
    );
  },
);
