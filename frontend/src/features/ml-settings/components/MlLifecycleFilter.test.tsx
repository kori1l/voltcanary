import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { act } from "react";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../../../i18n";
import { TestLanguage } from "../../../test/languages";
import en from "../../../i18n/locales/en.json";
import ru from "../../../i18n/locales/ru.json";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { StatusFilterSelect } from "./MlLifecycleFilter";

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage(TestLanguage.English);
});

it("keeps selection stable and translates options after changing language", async () => {
  const onChange = vi.fn().mockResolvedValue(undefined);
  render(
    <StatusFilterSelect
      label="Inventory"
      value={MlLifecycleStatusFilter.ARCHIVED}
      onChange={onChange}
    />,
  );
  expect(screen.getByRole("combobox")).toHaveValue(MlLifecycleStatusFilter.ARCHIVED);
  expect(screen.getByRole("option", { name: en["features.mlFilterArchived"] })).toBeVisible();
  await act(async () => {
    await i18n.changeLanguage(TestLanguage.Russian);
  });
  expect(screen.getByRole("option", { name: ru["features.mlFilterArchived"] })).toBeVisible();
  expect(screen.getByRole("combobox")).toHaveValue(MlLifecycleStatusFilter.ARCHIVED);
  fireEvent.change(screen.getByRole("combobox"), {
    target: { value: MlLifecycleStatusFilter.FAILED },
  });
  expect(onChange).toHaveBeenCalledWith(MlLifecycleStatusFilter.FAILED);
  fireEvent.change(screen.getByRole("combobox"), { target: { value: "unknown" } });
  expect(onChange).toHaveBeenCalledTimes(1);
});
