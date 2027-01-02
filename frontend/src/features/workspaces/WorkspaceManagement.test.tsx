import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { TestLanguage } from "../../test/languages";
import { WorkspaceManagement } from "./WorkspaceManagement";

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it.each([TestLanguage.English, TestLanguage.Russian])(
  "submits stable reviewed membership and resource values in %s",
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
        let result: unknown = [];
        if (method !== "GET") result = { saved: true };
        else if (path === "/workspaces")
          result = [
            { id: "workspace", name: "Contract workspace", ownerUserId: "owner", version: 1 },
          ];
        else if (path.endsWith("/members"))
          result = [{ userId: "member", role: "MEMBER", status: "ACTIVE" }];
        else if (path.endsWith("/teams"))
          result = [{ id: "team", name: "Contract team", userIds: ["member"] }];
        return new Response(JSON.stringify(result), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      }),
    );
    render(
      <MemoryRouter>
        <WorkspaceManagement />
      </MemoryRouter>,
    );
    await screen.findByRole("option", { name: "Contract workspace" });
    await userEvent.selectOptions(screen.getByLabelText(i18n.t("features.workspace")), "workspace");
    await screen.findByText(/member ·/);
    await userEvent.type(screen.getByLabelText(i18n.t("features.existingUserId")), "member");
    await userEvent.selectOptions(
      screen.getByLabelText(i18n.t("features.role")),
      screen.getByRole("option", { name: i18n.t("workspace.role.MANAGER") }),
    );
    expect(requests.filter((request) => request.method !== "GET")).toHaveLength(0);
    await userEvent.click(
      screen.getByLabelText(i18n.t("features.iReviewedTheSelectedChangeIdentitiesAndCapabilities")),
    );
    await userEvent.click(
      screen.getByRole("button", { name: i18n.t("features.saveReviewedMembership") }),
    );
    await waitFor(() =>
      expect(requests).toContainEqual({
        path: "/workspaces/workspace/members",
        method: "PUT",
        body: { userId: "member", role: "MANAGER", reviewed: true },
      }),
    );
    await screen.findByRole("status");
    await userEvent.type(screen.getByLabelText(i18n.t("features.personalAccountId")), "account");
    await userEvent.selectOptions(
      screen.getByLabelText(i18n.t("features.recipientKind")),
      screen.getByRole("option", { name: i18n.t("workspace.resourceSubject.TEAM") }),
    );
    await userEvent.selectOptions(screen.getByLabelText(i18n.t("features.recipient")), "team");
    await userEvent.selectOptions(
      screen.getByLabelText(i18n.t("features.scope")),
      screen.getByRole("option", { name: i18n.t("workspace.resourceScope.LOCATION") }),
    );
    await userEvent.selectOptions(
      screen.getByLabelText(i18n.t("features.capability")),
      screen.getByRole("option", { name: i18n.t("workspace.resourceAction.incident.ack") }),
    );
    await userEvent.type(screen.getByLabelText(i18n.t("features.ownedResourceId")), "location");
    await waitFor(() =>
      expect(
        screen.getByLabelText(
          i18n.t("features.iReviewedTheSelectedChangeIdentitiesAndCapabilities"),
        ),
      ).not.toBeChecked(),
    );
    await userEvent.click(
      screen.getByLabelText(i18n.t("features.iReviewedTheSelectedChangeIdentitiesAndCapabilities")),
    );
    await userEvent.click(
      screen.getByRole("button", { name: i18n.t("features.saveExplicitResourceGrant") }),
    );
    await waitFor(() =>
      expect(requests).toContainEqual({
        path: "/workspaces/workspace/resource-grants",
        method: "POST",
        body: {
          grant: {
            accountId: "account",
            subjectId: "team",
            subjectKind: "TEAM",
            action: "incident.ack",
            scopeKind: "LOCATION",
            resourceId: "location",
          },
          reviewed: true,
        },
      }),
    );
  },
);
