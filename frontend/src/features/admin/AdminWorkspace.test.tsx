import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { clearTokens, setSession } from "../../api/client";
import { AdminWorkspace } from "./AdminWorkspace";

afterEach(() => {
  cleanup();
  clearTokens();
  vi.unstubAllGlobals();
});
const operator = {
  id: "operator",
  email: "admin@example.test",
  role: "ADMIN",
  status: "ACTIVE",
  emailVerified: true,
};
const user = {
  id: "subject",
  email: "subject@example.test",
  role: "USER",
  status: "ACTIVE",
  emailVerified: true,
  createdAt: "2026-10-01T00:00:00Z",
  updatedAt: "2026-10-01T00:00:00Z",
};

describe("explicit administrator access changes", () => {
  it("keeps role drafts local, cancels without mutation and submits only a reviewed change", async () => {
    const requests: { path: string; method: string; body?: unknown }[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string, init?: RequestInit) => {
        const path = new URL(input).pathname;
        requests.push({
          path,
          method: init?.method ?? "GET",
          body: init?.body ? JSON.parse(String(init.body)) : undefined,
        });
        return new Response(
          JSON.stringify(
            path === "/auth/me"
              ? operator
              : path.endsWith("/role")
                ? { ...user, role: "SUPPORT" }
                : [user],
          ),
          { status: 200, headers: { "Content-Type": "application/json" } },
        );
      }),
    );
    render(
      <MemoryRouter>
        <AdminWorkspace />
      </MemoryRouter>,
    );
    await userEvent.selectOptions(
      await screen.findByLabelText("Role for subject@example.test"),
      "SUPPORT",
    );
    expect(requests.filter((request) => request.method !== "GET")).toHaveLength(0);
    await userEvent.click(screen.getByRole("button", { name: "Apply role" }));
    expect(await screen.findByRole("dialog")).toHaveTextContent("USER to SUPPORT");
    await userEvent.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "Cancel" }),
    );
    expect(requests.filter((request) => request.method !== "GET")).toHaveLength(0);
    await userEvent.click(screen.getByRole("button", { name: "Apply role" }));
    await userEvent.click(
      within(await screen.findByRole("dialog")).getByRole("button", { name: "Apply role change" }),
    );
    await waitFor(() =>
      expect(requests).toContainEqual({
        path: "/auth/admin/users/subject/role",
        method: "PATCH",
        body: { role: "SUPPORT" },
      }),
    );
    expect(await screen.findByText(/role changed to SUPPORT/)).toHaveAttribute("role", "status");
  });

  it.each(["USER", "SUPPORT"])("does not load administration data for %s", async (role) => {
    const fetch = vi.fn(
      async () =>
        new Response(JSON.stringify({ ...operator, role }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    );
    vi.stubGlobal("fetch", fetch);
    render(
      <MemoryRouter>
        <AdminWorkspace />
      </MemoryRouter>,
    );
    await screen.findByText("Administrator access required");
    expect(fetch).toHaveBeenCalledOnce();
    expect(screen.queryByRole("button", { name: "Refresh users" })).not.toBeInTheDocument();
  });
});

it("reads the profile again and closes administration when another user signs in", async () => {
  const session = (user: string) =>
    setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: user }))}.fixture`, "fixture");
  let role = "ADMIN";
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string) => {
      const body = new URL(input).pathname === "/auth/me" ? { ...operator, role } : [user];
      return new Response(JSON.stringify(body), { status: 200 });
    }),
  );
  session("operator");
  render(
    <MemoryRouter>
      <AdminWorkspace />
    </MemoryRouter>,
  );
  expect(await screen.findByRole("button", { name: "Refresh users" })).toBeInTheDocument();
  role = "USER";
  act(() => session("someone-else"));
  expect(await screen.findByText("Administrator access required")).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: "Refresh users" })).not.toBeInTheDocument();
});
