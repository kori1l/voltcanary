import { z } from "zod";

export const PlanningFailureSchema = z.enum([
  "PROVIDER_FAILED",
  "MODEL_OUTPUT_LIMIT",
  "PREPARATION_FAILED",
]);
export const PlanningFailure = PlanningFailureSchema.enum;
export type PlanningFailure = z.infer<typeof PlanningFailureSchema>;

export const PlanStatusSchema = z.enum([
  "ACTIVE",
  "WAITING_INPUT",
  "WAITING_CONFIRMATION",
  "WAITING_DATA",
  "PAUSED",
  "FAILED",
  "CANCELLED",
  "SUCCEEDED",
  "EXPIRED",
]);
export const PlanStatus = PlanStatusSchema.enum;
export type PlanStatus = z.infer<typeof PlanStatusSchema>;

export const StepStatusSchema = z.enum([
  "BLOCKED",
  "READY",
  "PREPARING",
  "WAITING_INPUT",
  "WAITING_CONFIRMATION",
  "WAITING_DATA",
  "EXECUTING",
  "SUCCEEDED",
  "FAILED",
  "UNKNOWN",
  "SUPERSEDED",
  "CANCELLED",
]);
export const StepStatus = StepStatusSchema.enum;
export type StepStatus = z.infer<typeof StepStatusSchema>;

export const ControlActionSchema = z.enum(["CANCEL", "RESUME", "RETRY"]);
export const ControlAction = ControlActionSchema.enum;
export type ControlAction = z.infer<typeof ControlActionSchema>;

export const ConsultationStatusSchema = z.enum([
  "QUEUED",
  "RUNNING",
  "WAITING_DATA",
  "WAITING_CHILD",
  "WAITING_USER",
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "STALE",
  "EXPIRED",
]);
export const ConsultationStatus = ConsultationStatusSchema.enum;
export type ConsultationStatus = z.infer<typeof ConsultationStatusSchema>;

export const terminalPlanStatuses: ReadonlySet<PlanStatus> = new Set([
  PlanStatus.SUCCEEDED,
  PlanStatus.CANCELLED,
  PlanStatus.EXPIRED,
]);
export const cancellableConsultationStatuses: ReadonlySet<ConsultationStatus> = new Set([
  ConsultationStatus.QUEUED,
  ConsultationStatus.RUNNING,
  ConsultationStatus.WAITING_DATA,
  ConsultationStatus.WAITING_CHILD,
  ConsultationStatus.WAITING_USER,
]);

export const OrchestrationProgressSchema = z.object({
  version: z.literal("assistant-v2"),
  planId: z.string().min(1),
  revision: z.number().int().nonnegative(),
  status: PlanStatusSchema,
  pendingQuestion: z.object({ questionId: z.string().min(1) }).nullish(),
  steps: z.array(
    z.object({
      stepId: z.string().min(1),
      intentId: z.string().min(1),
      status: StepStatusSchema,
      dependsOn: z.array(z.string()),
      reviewId: z.string().nullish(),
      diagnostic: z
        .object({ category: z.string(), code: z.string(), message: z.string() })
        .nullish(),
      existingDevices: z
        .array(z.object({ deviceId: z.string().uuid(), name: z.string().min(1) }))
        .optional(),
    }),
  ),
});
export type OrchestrationProgress = z.infer<typeof OrchestrationProgressSchema>;

export const AssistantConsultationSchema = z.object({
  id: z.string().min(1),
  revision: z.number().int().nonnegative(),
  status: ConsultationStatusSchema,
});
export type AssistantConsultation = z.infer<typeof AssistantConsultationSchema>;
