import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { NativeTablePane } from "./NativeTablePane";
import { nativeDataApi, type Page } from "./nativeDataApi";
import { sharingDataset } from "../../test/nativeSharingFixtures";
import { datasetCapabilityFixture } from "../../test/nativeCapabilityFixtures";
import messages from "../../test/fixtures/native-capability-messages.json";

afterEach(() => vi.restoreAllMocks());
it("refreshes localized capability reasons while preserving the row editor and its draft", async () => {
  vi.spyOn(nativeDataApi, "describe").mockResolvedValue(sharingDataset);
  const page: Page = {
    rows: [],
    nextCursor: null,
    completeness: "COMPLETE",
    truncationReason: null,
    readManifest: { dataVersion: 1, consistency: "LIVE" },
  };
  vi.spyOn(nativeDataApi, "query").mockResolvedValue(page);
  vi.spyOn(nativeDataApi, "capabilities").mockImplementation(async () => ({
    ...datasetCapabilityFixture,
    unavailableReasons: {
      IMPORT: i18n.resolvedLanguage === "ru" ? messages.ru.import : messages.en.import,
    },
  }));
  render(
    <MemoryRouter>
      <NativeTablePane
        id={sharingDataset.id}
        blocked={false}
        onPrepare={vi.fn(async () => {})}
        onEditingChange={vi.fn()}
        onArchive={vi.fn()}
      />
    </MemoryRouter>,
  );
  const add = screen.getByRole("button", { name: i18n.t("features.addRow") });
  await waitFor(() => expect(add).toBeEnabled());
  expect(screen.getByText(messages.en.import)).toBeVisible();
  fireEvent.click(add);
  const input = screen.getByRole("textbox", {
    name: i18n.t("nativeEditor.fieldValue", { field: "Name" }),
  });
  fireEvent.change(input, { target: { value: "Unsent draft" } });
  await act(async () => {
    await i18n.changeLanguage("ru");
  });
  expect(await screen.findByText(messages.ru.import)).toBeVisible();
  expect(
    screen.getByRole("textbox", { name: i18n.t("nativeEditor.fieldValue", { field: "Name" }) }),
  ).toHaveValue("Unsent draft");
  expect(nativeDataApi.describe).toHaveBeenCalledTimes(1);
  expect(nativeDataApi.query).toHaveBeenCalledTimes(1);
  expect(nativeDataApi.capabilities).toHaveBeenCalledTimes(2);
});
