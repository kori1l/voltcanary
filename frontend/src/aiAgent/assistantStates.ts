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
/** Steps that never reached an owner, so an expired plan can no longer complete them. */
export const undispatchedStepStatuses: ReadonlySet<StepStatus> = new Set([
  StepStatus.BLOCKED,
  StepStatus.READY,
  StepStatus.PREPARING,
  StepStatus.WAITING_INPUT,
  StepStatus.WAITING_CONFIRMATION,
  StepStatus.WAITING_DATA,
]);
/** The plan can still accept an answer to its pending question. */
export const answerablePlanStatuses: ReadonlySet<PlanStatus> = new Set([
  PlanStatus.ACTIVE,
  PlanStatus.WAITING_INPUT,
  PlanStatus.WAITING_CONFIRMATION,
  PlanStatus.WAITING_DATA,
]);
export const cancellableConsultationStatuses: ReadonlySet<ConsultationStatus> = new Set([
  ConsultationStatus.QUEUED,
  ConsultationStatus.RUNNING,
  ConsultationStatus.WAITING_DATA,
  ConsultationStatus.WAITING_CHILD,
  ConsultationStatus.WAITING_USER,
]);

export const QuestionChoiceSchema = z.object({
  label: z.string().min(1),
  bindings: z.array(
    z.object({
      field: z.string().min(1),
      binding: z.object({ kind: z.string().min(1), value: z.unknown().optional() }),
    }),
  ),
});
export type QuestionChoice = z.infer<typeof QuestionChoiceSchema>;

export const RefinementOutcomeTypeSchema = z.enum([
  "APPLIED",
  "ALREADY_SATISFIED",
  "KEPT",
  "RESTORED",
  "REJECTED",
]);
export const RefinementOutcomeType = RefinementOutcomeTypeSchema.enum;
export type RefinementOutcomeType = z.infer<typeof RefinementOutcomeTypeSchema>;

export const RefinementChangeKindSchema = z.enum([
  "DASHBOARD_RENAMED",
  "DASHBOARD_PERIOD",
  "WIDGET_ADDED",
  "WIDGET_REMOVED",
  "WIDGET_RENAMED",
  "WIDGET_DATA",
  "WIDGET_PERIOD",
  "WIDGET_DISPLAY",
  "WIDGET_TEXT",
  "WIDGET_MOVED",
  "WIDGET_RESIZED",
  "LAYOUT_REFLOWED",
]);
export const RefinementChangeKind = RefinementChangeKindSchema.enum;
export type RefinementChangeKind = z.infer<typeof RefinementChangeKindSchema>;

export const RefinementOutcomeSchema = z.object({
  type: RefinementOutcomeTypeSchema,
  requestId: z.string().uuid(),
  baseReviewId: z.string().uuid().nullish(),
  changes: z.array(
    z.object({
      kind: RefinementChangeKindSchema,
      widgetId: z.string().min(1).nullish(),
      title: z.string().min(1).nullish(),
      before: z.string().nullish(),
      after: z.string().nullish(),
    }),
  ),
  settledGoalIds: z.array(z.string().min(1)),
  openGoalIds: z.array(z.string().min(1)),
  failedChecks: z.array(z.string().min(1)),
});
export type RefinementOutcome = z.infer<typeof RefinementOutcomeSchema>;

export const OrchestrationProgressSchema = z.object({
  version: z.literal("assistant-v2"),
  planId: z.string().min(1),
  revision: z.number().int().nonnegative(),
  status: PlanStatusSchema,
  pendingQuestion: z
    .object({
      questionId: z.string().min(1),
      question: z.object({ choices: z.array(QuestionChoiceSchema) }),
    })
    .nullish(),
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
      refinementOutcome: RefinementOutcomeSchema.nullish(),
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
