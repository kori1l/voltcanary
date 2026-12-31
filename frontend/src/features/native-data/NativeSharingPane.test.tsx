import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import * as workspacesApi from "../workspaces/workspacesApi";
import { nativeDataApi } from "./nativeDataApi";
import { NativeSharingPane } from "./NativeSharingPane";
import type { SharingDefinition } from "./nativeSharingContract";
import {
  sharingDataset,
  sharingDefinition,
  sharingGrant,
  sharingIds,
  sharingId,
  sharingReview,
} from "../../test/nativeSharingFixtures";

beforeEach(() => {
  vi.spyOn(workspacesApi, "listWorkspaces").mockResolvedValue([
    { id: sharingIds.workspace, name: "Operations", ownerUserId: sharingIds.subject, version: 1 },
  ]);
  vi.spyOn(workspacesApi, "listMembers").mockResolvedValue([
    { userId: sharingIds.subject, role: "MEMBER", status: "ACTIVE" },
  ]);
  vi.spyOn(workspacesApi, "listTeams").mockResolvedValue([
    { id: sharingIds.team, name: "Operators", userIds: [] },
  ]);
  vi.spyOn(nativeDataApi, "grants").mockResolvedValue([sharingGrant]);
  vi.spyOn(nativeDataApi, "inspectSharing").mockResolvedValue(sharingReview);
});
afterEach(() => vi.restoreAllMocks());
it.each(["en", "ru"])(
  "localizes saved action, subject, status and row-count presentation in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    const translate = i18n.getFixedT(language);
    const records = Array.from({ length: 22 }, (_, index) => sharingId(index + 30));
    vi.mocked(nativeDataApi.inspectSharing).mockResolvedValue({
      ...sharingReview,
      definition: {
        ...sharingDefinition,
        policy: { ...sharingDefinition.policy, rows: { mode: "IDS", recordIds: records } },
      },
    });
    const view = render(
      <MemoryRouter initialEntries={[`/?sharingReview=${sharingIds.review}`]}>
        <NativeSharingPane dataset={sharingDataset} onClose={vi.fn()} />
      </MemoryRouter>,
    );
    await waitFor(() =>
      expect(screen.getByRole("status")).toHaveTextContent(
        translate("nativeSharing.reviewPrepared"),
      ),
    );
    expect(view.container).toHaveTextContent(
      translate("nativeSharing.selectedRows", { count: 22 }),
    );
    expect(view.container).toHaveTextContent(
      translate("nativeSharing.readableFields", { count: 1 }),
    );
    expect(view.container).toHaveTextContent(
      new Intl.ListFormat(language).format([
        translate("nativeSharing.actionRead"),
        translate("nativeSharing.actionHistory"),
      ]),
    );
    expect(screen.queryByText("PREPARED", { exact: true })).not.toBeInTheDocument();
    expect(screen.queryByText("USER", { exact: true })).not.toBeInTheDocument();
  },
);
it("keeps TEAM and action wire values when the form uses Russian labels", async () => {
  await i18n.changeLanguage("ru");
  const translate = i18n.getFixedT("ru");
  const definition: SharingDefinition = {
    ...sharingDefinition,
    subject: { kind: "TEAM", id: sharingIds.team },
  };
  const review = { ...sharingReview, definition };
  const prepare = vi.spyOn(nativeDataApi, "prepareSharing").mockResolvedValue(review);
  vi.mocked(nativeDataApi.inspectSharing).mockResolvedValue(review);
  render(
    <MemoryRouter>
      <NativeSharingPane dataset={sharingDataset} onClose={vi.fn()} />
    </MemoryRouter>,
  );
  await screen.findByRole("option", { name: "Operations" });
  fireEvent.change(screen.getByRole("combobox", { name: translate("features.workspace") }), {
    target: { value: sharingIds.workspace },
  });
  fireEvent.change(screen.getByRole("combobox", { name: translate("features.recipientType") }), {
    target: { value: "TEAM" },
  });
  await screen.findByRole("option", { name: "Operators" });
  fireEvent.change(screen.getByRole("combobox", { name: translate("features.team2") }), {
    target: { value: sharingIds.team },
  });
  fireEvent.click(screen.getByRole("checkbox", { name: `${translate("features.read")} Name` }));
  fireEvent.click(screen.getByRole("checkbox", { name: translate("features.allRows") }));
  fireEvent.click(screen.getByRole("checkbox", { name: translate("nativeSharing.actionHistory") }));
  expect(screen.queryByRole("checkbox", { name: "HISTORY" })).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: translate("features.reviewAccess") }));
  await waitFor(() =>
    expect(prepare).toHaveBeenCalledWith(sharingIds.dataset, definition, expect.any(String)),
  );
});

it("reports a workspace list that did not load and fills it after a retry", async () => {
  await i18n.changeLanguage("en");
  vi.mocked(workspacesApi.listWorkspaces).mockRejectedValueOnce(new Error("Offline"));
  render(
    <MemoryRouter>
      <NativeSharingPane dataset={sharingDataset} onClose={vi.fn()} />
    </MemoryRouter>,
  );
  expect(await screen.findByRole("alert")).toHaveTextContent(
    i18n.t("features.workspaceListUnavailable"),
  );
  fireEvent.click(screen.getByRole("button", { name: i18n.t("components.retry") }));
  expect(await screen.findByRole("option", { name: "Operations" })).toBeInTheDocument();
  expect(screen.queryByRole("alert")).not.toBeInTheDocument();
});
