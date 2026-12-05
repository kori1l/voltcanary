import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";
import i18n from "../../i18n";
import nativeAuthoring from "../../../../backend/common/common-vcl/src/test/resources/native-authoring/native-table-authoring.json";
import { NativeCollectionPreview, readNativeCollectionDefinition } from "./NativeCollectionPreview";
import { referenceResourceLabels } from "./nativeReferenceContract";

it.each(["en", "ru"])("renders admitted reference and field labels in %s", async (language) => {
  await i18n.changeLanguage(language);
  const t = i18n.getFixedT(language);
  const raw = nativeAuthoring.document.spec;
  const definition = readNativeCollectionDefinition({
    ...raw,
    fields: raw.fields.map((field) =>
      field.type === "REF"
        ? { ...field, target: { kind: "RESOURCE", resourceKind: "SPATIAL_FEATURE" } }
        : field,
    ),
  });
  expect(definition).not.toBeNull();
  const view = render(<NativeCollectionPreview definition={definition!} />);
  expect(
    screen.getByRole("region", { name: t("features.tableSchemaPreview") }),
  ).toBeInTheDocument();
  expect(view.container).toHaveTextContent(t("nativeField.reference"));
  expect(view.container).toHaveTextContent(t("nativeField.decimal"));
  expect(view.container).toHaveTextContent(t(referenceResourceLabels.SPATIAL_FEATURE));
});

it("rejects unknown reference metadata, duplicate identities and keys outside the preview", () => {
  const raw = nativeAuthoring.document.spec;
  expect(readNativeCollectionDefinition(raw)).not.toBeNull();
  expect(
    readNativeCollectionDefinition({
      ...raw,
      fields: raw.fields.map((field) =>
        field.type === "REF"
          ? { ...field, target: { kind: "RESOURCE", resourceKind: "TEAM" } }
          : field,
      ),
    }),
  ).toBeNull();
  expect(
    readNativeCollectionDefinition({ ...raw, fields: [...raw.fields, raw.fields[0]] }),
  ).toBeNull();
  expect(readNativeCollectionDefinition({ ...raw, keyFieldIds: ["outside"] })).toBeNull();
});
