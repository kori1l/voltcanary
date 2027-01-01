import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { nativeDataApi } from "./nativeDataApi";
import { NativeReviewPanel } from "./NativeReviewPanel";
import { mutationReview, mutationDataset } from "../../test/nativeReviewFixtures";
afterEach(() => vi.restoreAllMocks());
it.each(["en", "ru"])(
  "renders the prepared row title and status in %s while keeping exact integer text",
  async (language) => {
    await i18n.changeLanguage(language);
    const translate = i18n.getFixedT(language);
    render(
      <NativeReviewPanel
        review={mutationReview}
        scopedDataset={mutationDataset}
        busy={false}
        uncertain={false}
        onApply={vi.fn()}
        onInspect={vi.fn()}
        onClose={vi.fn()}
      />,
    );
    expect(
      screen.getByRole("heading", {
        name: translate("features.review3", {
          value0: translate("features.editRow"),
          value1: mutationReview.revision,
        }),
      }),
    ).toBeVisible();
    expect(screen.getByRole("status")).toHaveTextContent(translate("nativeReview.prepared"));
    expect(screen.getByText("9223372036854775806")).toBeVisible();
    expect(screen.queryByText("PREPARED", { exact: true })).not.toBeInTheDocument();
  },
);
it("keeps an unknown outcome inspect-only", async () => {
  const apply = vi.fn(),
    inspect = vi.fn();
  render(
    <NativeReviewPanel
      review={{ ...mutationReview, status: "UNKNOWN" }}
      scopedDataset={mutationDataset}
      busy={false}
      uncertain={false}
      onApply={apply}
      onInspect={inspect}
      onClose={vi.fn()}
    />,
  );
  await waitFor(() =>
    expect(screen.getByRole("status")).toHaveTextContent(
      i18n.t("features.outcomeUnconfirmedInspectTheExistingOperationBeforeContinuing"),
    ),
  );
  expect(
    screen.queryByRole("button", { name: i18n.t("features.confirmAndSave") }),
  ).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: i18n.t("features.inspectSavedOutcome") }));
  expect(inspect).toHaveBeenCalledOnce();
  expect(apply).not.toHaveBeenCalled();
});

it("reports a table description that did not load and retries it", async () => {
  await i18n.changeLanguage("en");
  const describe = vi
    .spyOn(nativeDataApi, "describe")
    .mockRejectedValueOnce(new Error("Offline"))
    .mockResolvedValue(mutationDataset);
  render(
    <NativeReviewPanel
      review={mutationReview}
      busy={false}
      uncertain={false}
      onApply={vi.fn()}
      onInspect={vi.fn()}
      onClose={vi.fn()}
    />,
  );
  expect(await screen.findByRole("alert")).toHaveTextContent(
    i18n.t("features.reviewedTableDidNotLoad"),
  );
  fireEvent.click(screen.getByRole("button", { name: i18n.t("components.retry") }));
  expect(
    await screen.findByRole("heading", { name: mutationDataset.definition.label }),
  ).toBeVisible();
  expect(describe).toHaveBeenCalledTimes(2);
});
