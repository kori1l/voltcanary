import { renderHook } from "@testing-library/react";
import { useEffect } from "react";
import { afterEach, beforeEach, expect, it } from "vitest";
import { clearTokens, setSession } from "../api/client";
import { saveScopedDraft, type DraftScope } from "./scopedDrafts";
import { useScopedDraftValue } from "./useScopedDraftValue";

beforeEach(() =>
  setSession(`${btoa("{}")}.${btoa(JSON.stringify({ sub: "user" }))}.fixture`, "fixture"),
);
afterEach(() => {
  clearTokens();
  localStorage.clear();
});

const initial = { family: "none", note: "" };
const decode = (value: Record<string, unknown>) => value as Partial<typeof initial>;
const scope = (accountId: string): DraftScope => ({
  userId: "user",
  accountId,
  entityId: "training",
  baseRevision: "1",
});

/** The training form and the dataset workbench align a restored draft this way. */
function useAlignedDraft(accountId: string, selectedFamily: string) {
  const [draft, setDraft] = useScopedDraftValue(scope(accountId), initial, decode);
  useEffect(() => {
    setDraft((previous) => ({ ...previous, family: selectedFamily }));
  }, [selectedFamily, setDraft]);
  return { draft, setDraft };
}

it("aligns a draft restored for another account with the current selection", () => {
  saveScopedDraft(scope("second"), { family: "outdated", note: "kept" }, Object.keys(initial));
  const { result, rerender } = renderHook(({ account }) => useAlignedDraft(account, "selected"), {
    initialProps: { account: "first" },
  });
  expect(result.current.draft).toEqual({ family: "selected", note: "" });
  rerender({ account: "second" });
  expect(result.current.draft).toEqual({ family: "selected", note: "kept" });
});

it("keeps the same updater while the draft scope is unchanged", () => {
  const { result, rerender } = renderHook(({ account }) => useAlignedDraft(account, "selected"), {
    initialProps: { account: "first" },
  });
  const first = result.current.setDraft;
  rerender({ account: "first" });
  expect(result.current.setDraft).toBe(first);
});
