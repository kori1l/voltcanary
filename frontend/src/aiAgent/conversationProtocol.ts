import { z } from "zod";
import { ConversationResourceStatus } from "./aiAgentApi";

export const ConversationRequestStatusSchema = z.enum([
  "PENDING",
  "COMPLETED",
  "FAILED",
  "UNKNOWN",
]);
export const ConversationRequestStatus = ConversationRequestStatusSchema.enum;
export type ConversationRequestStatus = z.infer<typeof ConversationRequestStatusSchema>;
export const ConversationMessageKindSchema = z.enum([
  "INPUT",
  "REPLY",
  "CONFIRMATION",
  "CONTROL",
  "EXECUTION",
]);
export const ConversationMessageKind = ConversationMessageKindSchema.enum;
export type ConversationMessageKind = z.infer<typeof ConversationMessageKindSchema>;
export const ConversationMessageRoleSchema = z.enum(["user", "assistant"]);
export const ConversationMessageRole = ConversationMessageRoleSchema.enum;
export type ConversationMessageRole = z.infer<typeof ConversationMessageRoleSchema>;
export const ConversationResourceStatusSchema = z.enum([
  ConversationResourceStatus.NONE,
  ConversationResourceStatus.AVAILABLE,
  ConversationResourceStatus.UNAVAILABLE,
  ConversationResourceStatus.EXPIRED,
]);
const messageRoles: Record<ConversationMessageKind, ConversationMessageRole> = {
  INPUT: ConversationMessageRole.user,
  REPLY: ConversationMessageRole.assistant,
  CONFIRMATION: ConversationMessageRole.user,
  CONTROL: ConversationMessageRole.user,
  EXECUTION: ConversationMessageRole.assistant,
};
export const SavedMessageVocabularySchema = z
  .object({
    role: ConversationMessageRoleSchema,
    kind: ConversationMessageKindSchema,
  })
  .refine(
    (message) => messageRoles[message.kind] === message.role,
    "Message kind and role disagree",
  );
export const CONVERSATION_MESSAGE_MAX_CHARACTERS = 2000;
