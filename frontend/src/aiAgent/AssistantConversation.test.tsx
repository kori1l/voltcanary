import { russianFixture } from "../test/russianFixtures";
import { mockAssistantFetch } from "../test/assistantConversationServer";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { AssistantDrawer } from "./AssistantDrawer";
import { clearTokens } from "../api/client";

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.restoreAllMocks();
  vi.useRealTimers();
});
const question = {
  planId: "first",
  summary: russianFixture("AssistantConversation.sample1"),
  explanation: russianFixture("AssistantConversation.sample2"),
  questions: [russianFixture("AssistantConversation.sample3")],
  planningStatus: "NEEDS_INPUT",
  executionStatus: "NEEDS_INPUT",
  confirmationRequired: false,
  actions: [],
  safetyNotes: [],
  clarification: {
    missingFields: ["name"],
    suggestedReply: russianFixture("AssistantConversation.sample4"),
    suggestionLabel: russianFixture("AssistantConversation.sample5"),
    suggestedValues: { name: russianFixture("AssistantConversation.sample6") },
  },
};
it("visibly sends a default name after a minute without executing or looping on another question", async () => {
  vi.useFakeTimers();
  const nameQuestion = {
    ...question,
    explanation: russianFixture("AssistantConversation.sample7"),
    questions: [russianFixture("AssistantConversation.sample8")],
  };
  const fetch = mockAssistantFetch()
    .mockResolvedValueOnce(new Response(JSON.stringify(nameQuestion), { status: 200 }))
    .mockResolvedValueOnce(
      new Response(JSON.stringify({ ...question, planId: "second" }), { status: 200 }),
    );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole("button", { name: "AI" }));
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: russianFixture("AssistantConversation.sample9") },
  });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Send message" }));
  });
  expect(
    screen.getByText(
      new RegExp(`I will select: ${russianFixture("AssistantConversation.sample6")}`, ""),
    ),
  ).toBeInTheDocument();
  await act(async () => {
    vi.advanceTimersByTime(60_000);
  });
  expect(fetch).toHaveBeenCalledTimes(2);
  expect(JSON.parse(String(fetch.mock.calls[1][1]?.body)).message).toContain(
    russianFixture("AssistantConversation.sample11"),
  );
  expect(screen.getByText("Automatically selected after one minute")).toBeInTheDocument();
  expect(
    screen.queryByText(
      new RegExp(
        "Use the suggested values: \\{\\{value0\\}\\}\\. Keep the other parameters unchanged\\.",
        "",
      ),
    ),
  ).not.toBeInTheDocument();
  await act(async () => {
    vi.advanceTimersByTime(120_000);
  });
  expect(fetch).toHaveBeenCalledTimes(2);
});
it("does not auto-answer after typing starts even if the draft is then erased", async () => {
  vi.useFakeTimers();
  const fetch = mockAssistantFetch().mockResolvedValue(
    new Response(JSON.stringify(question), { status: 200 }),
  );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole("button", { name: "AI" }));
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: russianFixture("AssistantConversation.sample12") },
  });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Send message" }));
  });
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: russianFixture("AssistantConversation.sample13") },
  });
  fireEvent.change(screen.getByRole("textbox"), { target: { value: "" } });
  await act(async () => {
    vi.advanceTimersByTime(120_000);
  });
  expect(fetch).toHaveBeenCalledTimes(1);
});
it("allows a new missing field while preventing repeated defaults for that field", async () => {
  vi.useFakeTimers();
  const periodQuestion = {
    ...question,
    planId: "period",
    clarification: {
      missingFields: ["period"],
      suggestedReply: russianFixture("AssistantConversation.sample14"),
      suggestionLabel: russianFixture("AssistantConversation.sample15"),
      suggestedValues: { period: "LAST_24_HOURS" },
    },
  };
  const fetch = mockAssistantFetch()
    .mockResolvedValueOnce(new Response(JSON.stringify(question), { status: 200 }))
    .mockResolvedValueOnce(new Response(JSON.stringify(periodQuestion), { status: 200 }))
    .mockResolvedValueOnce(
      new Response(JSON.stringify({ ...periodQuestion, planId: "period-again" }), { status: 200 }),
    );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole("button", { name: "AI" }));
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: russianFixture("AssistantConversation.sample16") },
  });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Send message" }));
  });
  await act(async () => {
    vi.advanceTimersByTime(60_000);
  });
  expect(fetch).toHaveBeenCalledTimes(2);
  await act(async () => {
    vi.advanceTimersByTime(60_000);
  });
  expect(fetch).toHaveBeenCalledTimes(3);
  await act(async () => {
    vi.advanceTimersByTime(120_000);
  });
  expect(fetch).toHaveBeenCalledTimes(3);
});
it("retains a slow request when minimized, shows elapsed time, and accepts its late reply", async () => {
  vi.useFakeTimers();
  let finish: (value: Response) => void = () => {};
  const fetch = mockAssistantFetch().mockImplementation(
    () =>
      new Promise((done) => {
        finish = done;
      }),
  );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  fireEvent.click(screen.getByRole("button", { name: "AI" }));
  fireEvent.change(screen.getByRole("textbox"), {
    target: { value: russianFixture("AssistantConversation.sample17") },
  });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Send message" }));
  });
  act(() => {
    vi.advanceTimersByTime(65_000);
  });
  expect(
    screen
      .getAllByRole("status")
      .some((element) => element.textContent?.includes("Preparing request…")),
  ).toBe(true);
  expect(screen.getByRole("timer")).toHaveTextContent("1:05");
  fireEvent.click(screen.getByRole("button", { name: "Minimize assistant" }));
  act(() => {
    vi.advanceTimersByTime(30_000);
  });
  fireEvent.click(screen.getByRole("button", { name: "AI" }));
  expect(screen.getByRole("timer")).toHaveTextContent("1:35");
  expect(fetch).toHaveBeenCalledTimes(1);
  await act(async () => {
    finish(new Response(JSON.stringify(question), { status: 200 }));
  });
  expect(screen.getByText(russianFixture("AssistantConversation.sample19"))).toBeInTheDocument();
  expect(screen.queryByRole("timer")).not.toBeInTheDocument();
  expect(screen.getByRole("textbox")).toHaveValue("");
});
it("retains a reviewed conversation across all modes and unsent refinements without extra requests", async () => {
  const fetch = mockAssistantFetch().mockResolvedValue(
    new Response(JSON.stringify(question), { status: 200 }),
  );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByRole("button", { name: "AI" }));
  await userEvent.type(
    screen.getByRole("textbox", { name: "Message to assistant" }),
    russianFixture("AssistantConversation.sample20"),
  );
  await userEvent.click(screen.getByRole("button", { name: "Send message" }));
  await screen.findByText(russianFixture("AssistantConversation.sample21"));
  await userEvent.type(
    screen.getByRole("textbox", { name: "Message to assistant" }),
    russianFixture("AssistantConversation.sample22"),
  );
  for (const mode of ["Sidebar", "Expand", "Floating window"]) {
    await userEvent.click(screen.getByRole("button", { name: "View and position" }));
    await userEvent.click(screen.getByRole("button", { name: mode }));
  }
  expect(screen.getByRole("textbox", { name: "Message to assistant" })).toHaveValue(
    russianFixture("AssistantConversation.sample26"),
  );
  expect(screen.getByText(russianFixture("AssistantConversation.sample27"))).toBeInTheDocument();
  expect(fetch).toHaveBeenCalledTimes(1);
  expect(JSON.parse(localStorage.getItem("voltcanary.assistant.window.v1")!)).toEqual({
    mode: "floating",
    position: "right",
  });
});
it("ignores late planning responses after identity changes", async () => {
  let resolve: (value: Response) => void = () => {};
  mockAssistantFetch().mockImplementation(
    () =>
      new Promise((done) => {
        resolve = done;
      }),
  );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByRole("button", { name: "AI" }));
  await userEvent.type(
    screen.getByRole("textbox"),
    russianFixture("AssistantConversation.sample28"),
  );
  await userEvent.click(screen.getByRole("button", { name: "Send message" }));
  act(() => clearTokens());
  await act(async () => resolve(new Response(JSON.stringify(question), { status: 200 })));
  expect(
    screen.queryByText(russianFixture("AssistantConversation.sample29")),
  ).not.toBeInTheDocument();
  expect(screen.getByRole("textbox")).toHaveValue("");
});
it("automatically runs read-only analysis and shows the returned explanation", async () => {
  const fetch = mockAssistantFetch().mockImplementation(
    async (input) =>
      new Response(
        JSON.stringify(
          String(input).endsWith("/execute")
            ? {
                planId: "first",
                status: "SUCCESS",
                actions: [
                  {
                    actionId: "read",
                    tool: "EXPLAIN_ALERT",
                    status: "SUCCESS",
                    result: { summary: russianFixture("AssistantConversation.sample30") },
                    error: null,
                  },
                ],
              }
            : {
                ...question,
                planningStatus: "READY",
                executionStatus: "READY",
                actions: [
                  {
                    id: "read",
                    tool: "EXPLAIN_ALERT",
                    title: russianFixture("AssistantConversation.sample31"),
                    description: "Read only",
                    requiresConfirmation: false,
                    parameters: {},
                  },
                ],
              },
        ),
        { status: 200 },
      ),
  );
  render(
    <MemoryRouter>
      <AssistantDrawer />
    </MemoryRouter>,
  );
  await userEvent.click(screen.getByRole("button", { name: "AI" }));
  await userEvent.type(
    screen.getByRole("textbox"),
    russianFixture("AssistantConversation.sample32"),
  );
  await userEvent.click(screen.getByRole("button", { name: "Send message" }));
  expect(
    await screen.findByText(russianFixture("AssistantConversation.sample33")),
  ).toBeInTheDocument();
  await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
});
