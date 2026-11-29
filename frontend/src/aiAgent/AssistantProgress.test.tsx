import { russianFixture } from "../test/russianFixtures";
import { act, cleanup, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { AssistantProgress } from "./AssistantProgress";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

it("keeps showing elapsed wait beyond both former limits without inventing stages", () => {
  vi.useFakeTimers();
  const view = render(<AssistantProgress phase="planning" />);
  act(() => {
    vi.advanceTimersByTime(95_000);
  });
  expect(screen.getByRole("status")).toHaveTextContent("Preparing request…");
  expect(screen.getByRole("timer")).toHaveTextContent("1:35");
  expect(
    screen.queryByText(new RegExp(russianFixture("AssistantProgress.sample1"), "")),
  ).not.toBeInTheDocument();
  view.rerender(<AssistantProgress phase="reading" />);
  expect(screen.getByRole("status")).toHaveTextContent("Reading data…");
  view.unmount();
  expect(vi.getTimerCount()).toBe(0);
});
