import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { clearTokens, setSession } from "../api/client";
import { WorkflowDraftProvider } from "../components/WorkflowDraftGuard";
import { mockAssistantFetch } from "../test/assistantConversationServer";
import { AssistantDrawer } from "./AssistantDrawer";
import { AssistantQuestionChoices } from "./AssistantQuestionChoices";
import { PlanStatus } from "./assistantStates";
import type { OrchestrationProgress } from "./conversationApi";

const FIRST_BUS = "Ring bus — North depot";
const SECOND_BUS = "Ring bus — South depot";
const UNSENT_TEXT = "and call it Night route";

afterEach(() => {
  cleanup();
  clearTokens();
  localStorage.clear();
  vi.restoreAllMocks();
});

const plan = (
  status: PlanStatus = PlanStatus.WAITING_INPUT,
  labels = [FIRST_BUS, SECOND_BUS],
): OrchestrationProgress => ({
  version: "assistant-v2",
  planId: "plan",
  revision: 1,
  status,
  pendingQuestion: {
    questionId: "question",
    question: { choices: labels.map((label) => ({ label })) },
  },
  steps: [],
});

it("offers every distinct choice and nothing when the question has none", () => {
  const view = render(
    <AssistantQuestionChoices
      plan={plan(PlanStatus.WAITING_INPUT, [FIRST_BUS, SECOND_BUS, FIRST_BUS])}
      disabled={false}
      onChoose={vi.fn()}
    />,
  );
  expect(screen.getAllByRole("button").map((button) => button.textContent)).toEqual([
    FIRST_BUS,
    SECOND_BUS,
  ]);
  view.rerender(
    <AssistantQuestionChoices
      plan={plan(PlanStatus.WAITING_INPUT, [])}
      disabled={false}
      onChoose={vi.fn()}
    />,
  );
  expect(screen.queryByRole("list")).not.toBeInTheDocument();
});

it.each([PlanStatus.EXPIRED, PlanStatus.CANCELLED, PlanStatus.FAILED])(
  "does not offer an answer to a %s plan",
  (status) => {
    render(<AssistantQuestionChoices plan={plan(status)} disabled={false} onChoose={vi.fn()} />);
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  },
);

it("sends the chosen name as the answer and keeps unsent text", async () => {
  setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: "choice-owner" }))}.fixture`, "fixture");
  const sent: string[] = [];
  mockAssistantFetch().mockImplementation(async (_input, options) => {
    sent.push(JSON.parse(String(options?.body)).message);
    return Response.json({
      planId: "plan",
      planningStatus: "NEEDS_INPUT",
      summary: "Which bus?",
      explanation: "Which bus?",
      confirmationRequired: false,
      safetyNotes: [],
      actions: [],
      questions: ["Which bus?"],
      clarification: {
        missingFields: ["deviceId"],
        suggestedReply: "",
        suggestionLabel: "",
        suggestedValues: {},
        requiresExplicitChoice: true,
      },
    });
  });
  const route = vi.mocked(globalThis.fetch).getMockImplementation()!;
  vi.mocked(globalThis.fetch).mockImplementation(async (input, options) => {
    const result = await route(input, options);
    if (!/\/ai-agent\/conversations\/[^/]+(\/messages)?$/.test(String(input))) return result;
    const body = await result.clone().json();
    return body.conversation && sent.length
      ? Response.json({ ...body, orchestration: sent.length === 1 ? plan() : undefined })
      : result;
  });
  render(
    <MemoryRouter>
      <WorkflowDraftProvider>
        <AssistantDrawer />
      </WorkflowDraftProvider>
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByRole("button", { name: "AI" }));
  const message = screen.getByRole("textbox", { name: "Message to assistant" });
  await userEvent.type(message, "Show the ring bus on a map");
  await userEvent.click(screen.getByRole("button", { name: "Send message" }));
  const choices = await screen.findByRole("list", { name: "Answer choices" });
  await userEvent.type(message, UNSENT_TEXT);
  await userEvent.click(within(choices).getByRole("button", { name: SECOND_BUS }));

  await waitFor(() => expect(sent).toEqual(["Show the ring bus on a map", SECOND_BUS]));
  await waitFor(() =>
    expect(screen.queryByRole("list", { name: "Answer choices" })).not.toBeInTheDocument(),
  );
  expect(screen.getByText(SECOND_BUS)).toBeInTheDocument();
  expect(message).toHaveValue(UNSENT_TEXT);
});
