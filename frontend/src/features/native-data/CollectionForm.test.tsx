import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { CollectionForm } from "./CollectionForm";
import {
  DraftReferenceKind,
  ReferenceResourceKind,
  ReferenceTargetKind,
  referenceResourceLabels,
  referenceSelection,
} from "./nativeReferenceContract";

it.each(["en", "ru"])(
  "localizes target choices and submits typed resource, dataset and self references in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    const t = i18n.getFixedT(language);
    const onPrepare = vi.fn();
    const datasetId = "00000000-0000-0000-0000-000000000001";
    const view = render(
      <CollectionForm
        busy={false}
        types={["TEXT", "REF"]}
        tables={[{ id: datasetId, label: "Orders", schemaRevision: 1 }]}
        resourceKinds={Object.values(ReferenceResourceKind)}
        onPrepare={onPrepare}
        onCancel={vi.fn()}
      />,
    );
    fireEvent.change(
      screen.getByRole("combobox", { name: t("features.columnValueType", { value0: 1 }) }),
      { target: { value: "REF" } },
    );
    const select = screen.getByRole("combobox", { name: t("features.referenceTarget") });
    for (const kind of Object.values(ReferenceResourceKind)) {
      expect(
        screen.getByRole("option", { name: t(referenceResourceLabels[kind]) }),
      ).toBeInTheDocument();
    }
    for (const reference of [
      { kind: ReferenceTargetKind.RESOURCE, resourceKind: ReferenceResourceKind.SPATIAL_FEATURE },
      { kind: ReferenceTargetKind.DATASET, datasetId },
      { kind: DraftReferenceKind.SELF },
    ]) {
      fireEvent.change(select, { target: { value: referenceSelection(reference) } });
      fireEvent.submit(view.container.querySelector("form")!);
      expect(onPrepare.mock.lastCall?.[0].fields[0].reference).toEqual(reference);
    }
  },
);
