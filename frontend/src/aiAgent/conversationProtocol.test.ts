import { afterEach, expect, it, vi } from "vitest";
import { t } from "../i18n";
import { getConversation, conversationMessages } from "./conversationApi";

afterEach(() => vi.unstubAllGlobals());
function reply(body: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify(body), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    ),
  );
}
const conversation = {
  id: "conversation",
  title: "Saved",
  revision: 0,
  lastPlanId: null,
  createdAt: "2026-12-04T00:00:00Z",
  updatedAt: "2026-12-04T00:00:00Z",
  expiresAt: "2026-12-05T00:00:00Z",
};
it.each(["READY", "RUNNING", 0, true])(
  "rejects a foreign request status from the detail API: %s",
  async (pendingStatus) => {
    reply({ conversation, plan: null, resourceStatus: "NONE", pendingStatus });
    await expect(getConversation("conversation")).rejects.toThrow(
      t("aiAgent.unableToLoadConversationHistory"),
    );
  },
);
it.each([null, "PENDING", "COMPLETED", "FAILED", "UNKNOWN"])(
  "retains admitted request status: %s",
  async (pendingStatus) => {
    reply({ conversation, plan: null, resourceStatus: "NONE", pendingStatus });
    expect((await getConversation("conversation")).pendingStatus).toBe(pendingStatus);
  },
);
it.each(["NONE", "AVAILABLE", "UNAVAILABLE", "EXPIRED"])(
  "retains resource availability independently: %s",
  async (resourceStatus) => {
    reply({ conversation, plan: null, resourceStatus, pendingStatus: null });
    expect((await getConversation("conversation")).resourceStatus).toBe(resourceStatus);
  },
);
it.each([
  ["INPUT", "user"],
  ["REPLY", "assistant"],
  ["CONFIRMATION", "user"],
  ["CONTROL", "user"],
  ["EXECUTION", "assistant"],
])("reads the supported journal kind and role: %s/%s", async (kind, role) => {
  const message = {
    id: "message",
    requestId: "request",
    sequence: 1,
    text: "Saved",
    kind,
    role,
    redacted: false,
  };
  reply({ items: [message], nextCursor: null });
  expect(await conversationMessages("conversation")).toEqual([message]);
});
it.each([
  ["TOOL", "assistant"],
  ["INPUT", "assistant"],
  ["EXECUTION", "user"],
  ["REPLY", "system"],
])("rejects foreign or inconsistent journal vocabulary: %s/%s", async (kind, role) => {
  reply({
    items: [
      {
        id: "message",
        requestId: "request",
        sequence: 1,
        text: "Saved",
        kind,
        role,
        redacted: false,
      },
    ],
    nextCursor: null,
  });
  await expect(conversationMessages("conversation")).rejects.toThrow(
    t("aiAgent.unableToLoadConversationHistory"),
  );
});
