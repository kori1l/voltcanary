import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import protocol from "../../../docs/target/ai-assistant-protocol.schema.json";
import { AssistantPlanProgress } from "./AssistantPlanProgress";
import {
  OrchestrationProgressSchema,
  RefinementChangeKindSchema,
  RefinementOutcomeTypeSchema,
  type RefinementOutcome,
} from "./assistantStates";

afterEach(cleanup);
const requestId = "03713728-bb99-4f7c-abf6-0a102863fc16";
const earlierRequest = "9f1ab0c4-1d0e-4f43-8f0b-6b1c1f1ad001";
const applied: RefinementOutcome = {
  type: "APPLIED",
  requestId,
  baseReviewId: earlierRequest,
  changes: [
    { kind: "WIDGET_RENAMED", widgetId: "map", title: "Route", before: "Map", after: "Route" },
    {
      kind: "WIDGET_PERIOD",
      widgetId: "history",
      title: "Speed",
      before: null,
      after: "LAST_6_HOURS",
    },
    { kind: "LAYOUT_REFLOWED" },
  ],
  settledGoalIds: ["g1"],
  openGoalIds: [],
  failedChecks: [],
};
/** Goes through the same parser as a server response, so an unknown token fails here too. */
const plan = (refinementOutcome: RefinementOutcome) =>
  OrchestrationProgressSchema.parse({
    version: "assistant-v2",
    planId: "plan",
    revision: 3,
    status: "WAITING_CONFIRMATION",
    steps: [
      {
        stepId: "edit",
        intentId: "CREATE_DASHBOARD",
        status: "WAITING_CONFIRMATION",
        dependsOn: [],
        refinementOutcome,
      },
    ],
  });
const show = (outcome: RefinementOutcome, turn = requestId) =>
  render(
    <AssistantPlanProgress
      plan={plan(outcome)}
      requestId={turn}
      busy={false}
      onControl={vi.fn()}
    />,
  );

it("lists the verified changes of the current request in readable words", () => {
  show(applied);
  const result = screen.getByRole("region", { name: "Checked result of this request" });
  expect(
    within(result)
      .getAllByRole("listitem")
      .map((item) => item.textContent),
  ).toEqual([
    "Renamed: “Map” → “Route”",
    "Period of “Speed”: dashboard period → Last 6 hours",
    "Other widgets shifted to make room",
  ]);
});

it("never presents an older result as the answer to the latest message", () => {
  show(applied, earlierRequest);
  expect(
    screen.getByRole("region", { name: "Checked result of an earlier request" }),
  ).toBeVisible();
  expect(screen.queryByRole("region", { name: "Checked result of this request" })).toBeNull();
});

it("says that a rejected edit changed nothing and keeps its requests open", () => {
  show({
    ...applied,
    type: "REJECTED",
    changes: [],
    settledGoalIds: [],
    openGoalIds: ["g1", "g2"],
    failedChecks: ["WIDGET_BINDING_CONSISTENT"],
  });
  expect(screen.getByRole("alert")).toHaveTextContent("The previous version is unchanged.");
  expect(screen.getByText("2 requests are still not done.")).toBeVisible();
  expect(screen.getByText("WIDGET_BINDING_CONSISTENT")).toBeInTheDocument();
  expect(screen.queryByText("The requested changes are in the new version.")).toBeNull();
});

it.each([
  ["ALREADY_SATISFIED", "The dashboard already matches this request. The version is unchanged."],
  ["KEPT", "The version was kept without changes."],
  ["RESTORED", "The saved version was restored exactly."],
] as const)("explains %s without claiming a new change", (type, text) => {
  show({ ...applied, type, changes: [] });
  expect(screen.getByRole("status")).toHaveTextContent(text);
});

it("accepts exactly the tokens of the published protocol", () => {
  const schema = protocol.$defs.refinementOutcome.properties;
  expect(RefinementOutcomeTypeSchema.options).toEqual(schema.type.enum);
  expect(RefinementChangeKindSchema.options).toEqual(schema.changes.items.properties.kind.enum);
});
