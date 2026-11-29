import { russianFixture } from "../test/russianFixtures";
import { mockAssistantFetch } from "../test/assistantConversationServer";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { AiAgentPage } from "../pages/AiAgentPage";
import { AssistantDrawer } from "./AssistantDrawer";
import { WorkflowDraftProvider } from "../components/WorkflowDraftGuard";
import { clearTokens, setSession } from "../api/client";

afterEach(() => {
  cleanup();
  clearTokens();
  localStorage.clear();
  vi.restoreAllMocks();
});
const question = {
  planId: "question",
  version: 1,
  payloadDigest: "old",
  planningStatus: "NEEDS_INPUT",
  executionStatus: "NEEDS_INPUT",
  summary: russianFixture("PlanClarificationWorkflow.sample1"),
  explanation: russianFixture("PlanClarificationWorkflow.sample2"),
  questions: [russianFixture("PlanClarificationWorkflow.sample3")],
  actions: [],
  safetyNotes: [],
  confirmationRequired: false,
};
const ready = {
  ...question,
  planId: "clarified",
  payloadDigest: "new",
  planningStatus: "READY",
  executionStatus: "READY",
  summary: russianFixture("PlanClarificationWorkflow.sample4"),
  questions: [],
  confirmationRequired: true,
  actions: [
    {
      id: "create",
      tool: "CREATE_DASHBOARD",
      title: russianFixture("PlanClarificationWorkflow.sample5"),
      description: "Private draft",
      requiresConfirmation: true,
      parameters: {},
    },
  ],
};

it.each(["page", "drawer"])(
  "continues a clarification in the %s and preserves the answer for retry",
  async (surface) => {
    setSession(`${btoa("{}")}\.${btoa(JSON.stringify({ sub: "reply-owner" }))}.fixture`, "fixture");
    let replies = 0;
    const fetch = mockAssistantFetch().mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith("/clarifications")) {
        replies++;
        return new Response(
          JSON.stringify(replies === 1 ? { message: "Temporary clarification outage" } : ready),
          { status: replies === 1 ? 502 : 200 },
        );
      }
      return new Response(JSON.stringify(url.endsWith("/plans") ? question : []), { status: 200 });
    });
    const router = createMemoryRouter(
      [
        {
          element: (
            <WorkflowDraftProvider>
              <Outlet />
            </WorkflowDraftProvider>
          ),
          children: [
            {
              path: "/ai-agent",
              element: (
                <>
                  <AiAgentPage />
                  <AssistantDrawer />
                </>
              ),
            },
            { path: "/vehicles", element: <AssistantDrawer /> },
          ],
        },
      ],
      { initialEntries: [surface === "page" ? "/ai-agent" : "/vehicles"] },
    );
    render(<RouterProvider router={router} />);
    if (surface === "drawer") await userEvent.click(screen.getByRole("button", { name: "AI" }));
    const request = await screen.findByRole("textbox", { name: "Message to assistant" });
    await userEvent.clear(request);
    await userEvent.type(request, russianFixture("PlanClarificationWorkflow.sample6"));
    await userEvent.click(screen.getByRole("button", { name: "Send message" }));
    await screen.findByText(russianFixture("PlanClarificationWorkflow.sample7"));
    const answer = screen.getByRole("textbox", { name: "Message to assistant" });
    await userEvent.type(answer, russianFixture("PlanClarificationWorkflow.sample8"));
    if (surface === "drawer") {
      await userEvent.click(screen.getByRole("button", { name: "Minimize assistant" }));
      await userEvent.click(screen.getByRole("button", { name: "AI" }));
      expect(answer).toHaveValue(russianFixture("PlanClarificationWorkflow.sample9"));
    }
    await userEvent.click(screen.getByRole("button", { name: "Send message" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Send message" })).toBeEnabled());
    expect(answer).toHaveValue(russianFixture("PlanClarificationWorkflow.sample10"));
    expect(
      screen.getByText(russianFixture("PlanClarificationWorkflow.sample11")),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Send message" }));
    expect(
      await screen.findByRole("heading", {
        name: russianFixture("PlanClarificationWorkflow.sample12"),
      }),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Create this dashboard" })).toBeEnabled();
    expect(screen.getByRole("textbox", { name: "Message to assistant" })).toHaveValue("");
    expect(
      screen.getByText(russianFixture("PlanClarificationWorkflow.sample6"), { selector: "p" }),
    ).toBeInTheDocument();
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/execute"))).toBe(false);
    expect(replies).toBe(2);
    await userEvent.type(
      screen.getByRole("textbox", { name: "Message to assistant" }),
      russianFixture("PlanClarificationWorkflow.sample13"),
    );
    expect(screen.getByRole("button", { name: "Create this dashboard" })).toBeDisabled();
    expect(fetch.mock.calls.some(([url]) => String(url).endsWith("/execute"))).toBe(false);
  },
);
