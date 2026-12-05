import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { NativeRowFilter } from "./NativeRowFilter";
import { queryCapabilityFixture } from "../../test/nativeCapabilityFixtures";

it.each(["en", "ru"])(
  "localizes conditions and boolean values while submitting stable filter codes in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    const t = i18n.getFixedT(language);
    const onFilter = vi.fn();
    render(
      <NativeRowFilter
        fields={[{ id: "enabled", label: "Enabled", type: "BOOLEAN", nullable: true }]}
        indexes={["enabled"]}
        capabilities={queryCapabilityFixture}
        active={null}
        busy={false}
        onFilter={onFilter}
      />,
    );
    fireEvent.change(screen.getByRole("combobox", { name: t("features.filterField") }), {
      target: { value: "enabled" },
    });
    expect(screen.getByRole("option", { name: t("nativeQuery.equals") })).toHaveValue("eq");
    fireEvent.change(screen.getByRole("combobox", { name: t("features.condition") }), {
      target: { value: "eq" },
    });
    expect(screen.getByRole("option", { name: t("features.true") })).toHaveValue("true");
    fireEvent.change(screen.getByRole("combobox", { name: t("features.value2") }), {
      target: { value: "true" },
    });
    fireEvent.click(screen.getByRole("button", { name: t("features.applyFilter") }));
    expect(onFilter).toHaveBeenCalledWith({
      fieldId: "enabled",
      method: "eq",
      literal: { type: "BOOLEAN", value: true },
    });
  },
);
