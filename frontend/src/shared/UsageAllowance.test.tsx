import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, it, expect, vi } from "vitest";
import { UsageAllowance } from "./UsageAllowance";
import { t } from "../i18n";
import { apiRequest } from "../api/client";
vi.mock("../api/client", () => ({ apiRequest: vi.fn() }));
afterEach(cleanup);
it("shows the limiting meter and drops stale allowances on failure", async () => {
  vi.mocked(apiRequest)
    .mockResolvedValueOnce({
      plan: "TRIAL",
      period: { start: "2026-01-01T00:00:00Z", end: "2026-01-02T00:00:00Z" },
      decision: { reason: "EXHAUSTED", recovery: "WAIT_OR_UPGRADE", meter: "TURN", remaining: 0 },
      remaining: { DEVICE: 2, TURN: 0 },
    })
    .mockRejectedValueOnce(new Error());
  const user = userEvent.setup();
  render(<UsageAllowance />);
  await user.click(screen.getByText(t("usage.title")));
  expect(await screen.findByText("2")).toBeTruthy();
  expect(screen.getByText((text) => text.includes(t("usage.WAIT_OR_UPGRADE")))).toBeTruthy();
  await user.click(screen.getByText(t("usage.refresh")));
  expect(await screen.findByText((text) => text.includes(t("usage.RETRY_LATER")))).toBeTruthy();
  expect(screen.queryByText("2")).toBeNull();
});
