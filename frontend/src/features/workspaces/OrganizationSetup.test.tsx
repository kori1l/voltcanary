import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { clearTokens, setSession } from "../../api/client";
import i18n from "../../i18n";
import { OrganizationSetup } from "./OrganizationSetup";
import { OrganizationCapability } from "./organizationApi";
import { WorkspaceMemberStatus, WorkspaceRole } from "./workspaceContract";

afterEach(() => {
  cleanup();
  clearTokens();
  vi.unstubAllGlobals();
});

it("requires a new review after the owner changes the proposed configuration rights", async () => {
  setSession("fixture", crypto.randomUUID());
  const owner = crypto.randomUUID();
  const workspace = { id: crypto.randomUUID(), name: "North", ownerUserId: owner, version: 1 };
  const member = { userId: owner, role: WorkspaceRole.OWNER, status: WorkspaceMemberStatus.ACTIVE };
  const refresh = vi.fn();
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(
      Response.json({
        name: workspace.name,
        accountId: crypto.randomUUID(),
        membership: { ...member, workspaceId: workspace.id },
      }),
    )
    .mockResolvedValueOnce(Response.json([]))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal("fetch", fetcher);
  render(
    <OrganizationSetup
      workspace={workspace}
      members={[member]}
      onSelectAccount={vi.fn()}
      refresh={refresh}
    />,
  );
  const user = userEvent.setup();
  await user.selectOptions(await screen.findByRole("combobox"), owner);
  const save = await screen.findByRole("button", { name: i18n.t("organization.save") });
  const review = screen.getByLabelText(i18n.t("organization.review", { name: workspace.name }));
  expect(save).toBeDisabled();
  await user.click(review);
  expect(save).toBeEnabled();
  await user.click(screen.getByLabelText(i18n.t("organization.capability.EQUIPMENT")));
  expect(save).toBeDisabled();
  await user.click(review);
  await user.click(save);
  await waitFor(() => expect(refresh).toHaveBeenCalledOnce());
  const [url, request] = fetcher.mock.calls[fetcher.mock.calls.length - 1];
  expect(url).toContain(
    `/workspaces/${workspace.id}/resource-accounts/organization/permissions/${owner}`,
  );
  expect(JSON.parse(request.body)).toEqual({
    capabilities: [OrganizationCapability.Equipment],
    reviewed: true,
  });
});
