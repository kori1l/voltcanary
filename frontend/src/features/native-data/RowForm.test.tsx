import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { RowForm } from "./RowForm";
import { sharingDataset, sharingIds } from "../../test/nativeSharingFixtures";

it.each(["en", "ru"])(
  "localizes editing controls while retaining mode and boolean wires in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    const t = i18n.getFixedT(language);
    const onPrepare = vi.fn();
    const dataset = {
      ...sharingDataset,
      definition: {
        ...sharingDataset.definition,
        keyFieldIds: [],
        fields: [{ id: sharingIds.field, label: "Flag", type: "BOOLEAN" as const, nullable: true }],
      },
    };
    render(
      <RowForm
        dataset={dataset}
        operation="INSERT"
        busy={false}
        onPrepare={onPrepare}
        onCancel={vi.fn()}
      />,
    );
    const mode = screen.getByRole("combobox", {
      name: t("nativeEditor.fieldAction", { field: "Flag" }),
    });
    expect(mode).toHaveValue("UNCHANGED");
    fireEvent.change(mode, { target: { value: "VALUE" } });
    expect(screen.getByRole("option", { name: t("features.true") })).toHaveValue("true");
    fireEvent.change(
      screen.getByRole("combobox", { name: t("nativeEditor.fieldValue", { field: "Flag" }) }),
      { target: { value: "true" } },
    );
    fireEvent.click(
      screen.getByRole("button", {
        name: t("features.review4", { value0: t("nativeEditor.row") }),
      }),
    );
    expect(onPrepare).toHaveBeenCalledWith({
      [sharingIds.field]: { mode: "VALUE", value: "true" },
    });
  },
);
