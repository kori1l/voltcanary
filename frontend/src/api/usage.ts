import { z } from "zod";
export const meter = z.enum([
  "DEVICE",
  "TURN",
  "PROVIDER",
  "TOKENS",
  "COST_MICROS",
  "CONCURRENCY",
  "SIMULATOR",
  "SIMULATOR_SECONDS",
  "INGRESS",
  "NOTIFICATION",
  "OUTBOUND",
  "RETENTION_DAYS",
]);
const reason = z.enum([
  "AVAILABLE",
  "UNASSIGNED",
  "SUSPENDED",
  "EXPIRED",
  "EXHAUSTED",
  "GLOBAL_LIMIT",
  "STOPPED",
  "UNAVAILABLE",
  "CONFLICT",
]);
const recovery = z.enum([
  "CONTINUE",
  "WAIT_OR_UPGRADE",
  "CONTACT_OPERATOR",
  "RETRY_LATER",
  "RELOAD",
]);
const decision = z.object({
  reason,
  recovery,
  meter: meter.nullish(),
  remaining: z.number().nonnegative(),
});
export const allowance = z.object({
  plan: z.enum(["TRIAL", "CONTRACT"]).nullish(),
  period: z.object({ start: z.iso.datetime(), end: z.iso.datetime() }).nullish(),
  decision,
  remaining: z.partialRecord(meter, z.number().nonnegative()),
});
export function usageMessage(
  value: unknown,
  t: (
    key: `usage.${z.infer<typeof meter> | z.infer<typeof reason> | Exclude<z.infer<typeof recovery>, "CONTINUE">}`,
  ) => string,
) {
  const result = decision.safeParse(value);
  if (!result.success || result.data.reason === reason.enum.AVAILABLE) return;
  const d = result.data;
  return [
    d.meter && t(`usage.${d.meter}`),
    t(`usage.${d.reason}`),
    d.recovery !== recovery.enum.CONTINUE && t(`usage.${d.recovery}`),
  ]
    .filter(Boolean)
    .join(" · ");
}
