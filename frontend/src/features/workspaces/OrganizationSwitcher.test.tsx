import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { MemoryRouter, useLocation } from "react-router-dom";
import { useSyncExternalStore } from "react";
import {
  apiRequest,
  clearTokens,
  selectOrganization,
  selectedOrganization,
  sessionIdentityRevision,
  setSession,
  subscribeSession,
} from "../../api/client";
import { OrganizationGuard } from "./OrganizationGuard";
import { OrganizationSwitcher } from "./OrganizationSwitcher";
import i18n from "../../i18n";

const actor = crypto.randomUUID();
const workspace = crypto.randomUUID();

function Shell() {
  const revision = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  const location = useLocation();
  return (
    <div key={revision}>
      <OrganizationSwitcher actor={actor} />
      <output>{location.pathname + location.search}</output>
      <input type="checkbox" />
    </div>
  );
}

it("drops cached data on a denied request after membership removal without selecting personal data", async () => {
  setSession("fixture", crypto.randomUUID());
  selectOrganization(workspace);
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(
      Response.json({
        accountId: crypto.randomUUID(),
        name: "North",
        membership: { workspaceId: workspace, userId: actor, role: "MEMBER" },
      }),
    )
    .mockImplementation(async () => new Response(null, { status: 403 }));
  vi.stubGlobal("fetch", fetcher);
  render(
    <MemoryRouter>
      <OrganizationGuard>
        <p>Cold store</p>
      </OrganizationGuard>
    </MemoryRouter>,
  );
  await screen.findByText("Cold store");
  await expect(apiRequest("/devices")).rejects.toThrow();
  await screen.findByRole("alert");
  expect(screen.queryByText("Cold store")).toBeNull();
  expect(selectedOrganization()).toBe(workspace);
});

afterEach(() => {
  cleanup();
  clearTokens();
  vi.unstubAllGlobals();
});

it("replaces a private deep link and resets pending review when selecting an authorized company", async () => {
  setSession("fixture", crypto.randomUUID());
  const headers: Headers[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, options: RequestInit) => {
      const path = new URL(url).pathname;
      headers.push(new Headers(options.headers));
      return Response.json(
        path === "/workspaces"
          ? [{ id: workspace, name: "North" }]
          : {
              accountId: crypto.randomUUID(),
              name: "North",
              membership: { workspaceId: workspace, userId: actor, role: "MEMBER" },
            },
      );
    }),
  );
  render(
    <MemoryRouter initialEntries={["/devices/private?review=old"]}>
      <Shell />
    </MemoryRouter>,
  );
  const user = userEvent.setup();
  await user.click(screen.getByRole("checkbox"));
  await screen.findByRole("option", { name: "North" });
  await user.selectOptions(screen.getByLabelText(i18n.t("organization.context")), workspace);
  await waitFor(() => expect(selectedOrganization()).toBe(workspace));
  expect(screen.getByRole("checkbox")).not.toBeChecked();
  expect(screen.getByRole("status")).toHaveTextContent(/^\/devices$/);
  await apiRequest("/devices");
  expect(headers[headers.length - 1]?.get("X-Organization-Workspace")).toBe(workspace);
  setSession("another", crypto.randomUUID());
  expect(selectedOrganization()).toBeNull();
});

it("rejects an old response after a context switch even with the same token", async () => {
  setSession("fixture", crypto.randomUUID());
  let finish!: (value: Response) => void;
  vi.stubGlobal(
    "fetch",
    vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          finish = resolve;
        }),
    ),
  );
  const old = apiRequest("/devices");
  selectOrganization(workspace);
  finish(Response.json([{ name: "Private" }]));
  await expect(old).rejects.toThrow();
});
