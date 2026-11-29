import { russianFixture } from "../test/russianFixtures";
import { expect, it } from "vitest";
import { assistantDefaultReply } from "./assistantDefaultReply";
import type { AgentPlan } from "./aiAgentApi";
import { PlanningFailure } from "./assistantStates";

const plan: AgentPlan = {
  planId: "task",
  summary: "Question",
  explanation: russianFixture("assistantDefaultReply.sample1"),
  questions: [russianFixture("assistantDefaultReply.sample2")],
  planningStatus: "NEEDS_INPUT",
  actions: [],
  confirmationRequired: false,
  safetyNotes: [],
};
it("does not infer a default from words in a question", () => {
  expect(assistantDefaultReply(plan)).toBeNull();
});
it("does not automatically choose an ambiguous source", () => {
  expect(
    assistantDefaultReply({
      ...plan,
      clarification: {
        missingFields: ["sourceId"],
        suggestedReply: "source A",
        suggestionLabel: "Source A",
        suggestedValues: { sourceId: "source-A" },
        requiresExplicitChoice: true,
      },
    }),
  ).toBeNull();
});
it("uses model-proposed values for any declared missing field without domain-specific guesses", () => {
  expect(
    assistantDefaultReply({
      ...plan,
      clarification: {
        missingFields: ["chartStyle"],
        suggestedReply: russianFixture("assistantDefaultReply.sample3"),
        suggestionLabel: russianFixture("assistantDefaultReply.sample4"),
        suggestedValues: { chartStyle: "step" },
      },
    }),
  ).toEqual({
    message:
      'Use the suggested values: {"chartStyle":"step"}. Keep the other parameters unchanged.',
    label: "step",
  });
});
it.each(Object.values(PlanningFailure))(
  "does not offer defaults for diagnostic code %s",
  (failure) => {
    expect(
      assistantDefaultReply({
        ...plan,
        safetyNotes: [failure],
        clarification: {
          missingFields: ["name"],
          suggestedReply: "Use name",
          suggestionLabel: "Name",
          suggestedValues: { name: "Name" },
        },
      }),
    ).toBeNull();
  },
);
it("requires concrete values rather than automatically sending another question", () => {
  expect(
    assistantDefaultReply({
      ...plan,
      clarification: {
        missingFields: ["name"],
        suggestedReply: russianFixture("assistantDefaultReply.sample6"),
        suggestionLabel: russianFixture("assistantDefaultReply.sample7"),
        suggestedValues: {},
      },
    }),
  ).toBeNull();
});
