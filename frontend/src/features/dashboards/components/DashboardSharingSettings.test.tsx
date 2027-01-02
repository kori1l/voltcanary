import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../../../i18n";
import { TestLanguage } from "../../../test/languages";
import { DashboardSharingSettings } from "./DashboardSharingSettings";
import { dashboardAudience } from "../model/dashboardSharingApi";
import { getDashboard } from "../../../dashboards/dashboardsApi";

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it.each([TestLanguage.English, TestLanguage.Russian])(
  "submits reviewed sharing values independently from %s labels",
  async (language) => {
    await i18n.changeLanguage(language);
    const requests: { path: string; method: string; body?: unknown }[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string, init?: RequestInit) => {
        const path = new URL(input).pathname;
        const method = init?.method ?? "GET";
        requests.push({
          path,
          method,
          body: init?.body ? JSON.parse(String(init.body)) : undefined,
        });
        const result =
          path === "/workspaces"
            ? [{ id: "workspace", name: "Contract workspace", ownerUserId: "owner", version: 1 }]
            : { dashboardId: "dashboard", workspaceId: "workspace", version: 3, audience: [] };
        return new Response(JSON.stringify(result), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      }),
    );
    render(
      <MemoryRouter>
        <DashboardSharingSettings id="dashboard" />
      </MemoryRouter>,
    );
    const recipient = await screen.findByLabelText(i18n.t("features.activeWorkspaceRecipientId"));
    await userEvent.type(recipient, "recipient");
    await userEvent.selectOptions(
      screen.getByLabelText(i18n.t("features.recipientKind")),
      screen.getByRole("option", { name: i18n.t("dashboardSharing.recipient.TEAM") }),
    );
    await userEvent.click(screen.getByLabelText(i18n.t("dashboardSharing.capability.EDIT")));
    expect(requests.filter((request) => request.method !== "GET")).toHaveLength(0);
    expect(screen.getByLabelText(i18n.t("dashboardSharing.capability.VIEW"))).toBeChecked();
    expect(screen.getByLabelText(i18n.t("dashboardSharing.capability.VIEW"))).toBeDisabled();
    await userEvent.click(
      screen.getByLabelText(
        i18n.t("features.iReviewedTheWorkspaceRecipientAndExplicitCapabilities"),
      ),
    );
    await userEvent.click(
      screen.getByRole("button", { name: i18n.t("features.saveReviewedDashboardGrant") }),
    );
    await waitFor(() =>
      expect(requests.filter((request) => request.method !== "GET")).toEqual([
        {
          path: "/dashboards/dashboard/grants",
          method: "PUT",
          body: {
            audience: [
              { subjectId: "recipient", subjectKind: "TEAM", capabilities: ["VIEW", "EDIT"] },
            ],
            expectedVersion: 3,
            reviewed: true,
          },
        },
      ]),
    );
  },
);

it.each(["DELETE", "RESTORE", "device.read", "view", 0, true])(
  "rejects a malformed or foreign sharing capability %s from the API",
  async (capability) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(
        async () =>
          new Response(
            JSON.stringify({
              dashboardId: "dashboard",
              workspaceId: "workspace",
              version: 3,
              audience: [
                { subjectId: "recipient", subjectKind: "USER", capabilities: ["VIEW", capability] },
              ],
            }),
            { status: 200, headers: { "Content-Type": "application/json" } },
          ),
      ),
    );
    await expect(dashboardAudience("dashboard")).rejects.toThrow();
  },
);

it.each(["EDIT", "device.read", 0, true])(
  "rejects a malformed view permission %s before rendering dashboard controls",
  async (permission) => {
    vi.stubGlobal(
      "fetch",
      vi.fn(
        async () =>
          new Response(JSON.stringify({ permissions: ["view", permission] }), {
            status: 200,
            headers: { "Content-Type": "application/json" },
          }),
      ),
    );
    await expect(getDashboard("dashboard")).rejects.toThrow();
  },
);
