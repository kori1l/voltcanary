import { afterEach, describe, expect, it, vi } from "vitest";
import { ZodError } from "zod";
import i18n from "../i18n";
import protocol from "../../../docs/target/ai-assistant-protocol.schema.json";
import {
  PlanStatusSchema,
  StepStatusSchema,
  ControlActionSchema,
  AssistantConsultationSchema,
} from "./assistantStates";
import { getConversation } from "./conversationApi";
import { me } from "../auth/authApi";

afterEach(() => vi.unstubAllGlobals());

describe("closed wire states", () => {
  it("matches the authoritative assistant protocol sets", () => {
    expect(PlanStatusSchema.options).toEqual(protocol.$defs.planState.properties.status.enum);
    expect(StepStatusSchema.options).toEqual(protocol.$defs.stepState.properties.status.enum);
    expect(ControlActionSchema.options).toEqual(
      protocol.$defs.controlRequest.properties.action.enum,
    );
  });

  it("rejects an unsupported orchestration state at the API boundary", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            conversation: { id: "conversation-1" },
            orchestration: {
              version: "assistant-v2",
              planId: "plan-1",
              revision: 1,
              status: "TYPO",
              steps: [],
            },
          }),
        ),
      ),
    );
    await expect(getConversation("conversation-1")).rejects.toThrow(
      i18n.t("aiAgent.unableToLoadConversationHistory"),
    );
  });

  it("rejects unsupported identity roles and consultation states", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            id: "user-1",
            email: "operator@example.test",
            role: "SUPERUSER",
            status: "ACTIVE",
            emailVerified: true,
          }),
        ),
      ),
    );
    await expect(me()).rejects.toBeInstanceOf(ZodError);
    expect(
      AssistantConsultationSchema.safeParse({ id: "task-1", revision: 1, status: "RUNING" })
        .success,
    ).toBe(false);
  });
});
