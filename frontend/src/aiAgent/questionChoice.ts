import { z } from "zod";
import type { QuestionChoice } from "./assistantStates";

const DEVICE_FIELDS: ReadonlySet<string> = new Set(["deviceId", "deviceIds"]);
const LITERAL_BINDING = "literal";
const SINGLE_DEVICE = 1;
const DeviceIdsSchema = z.union([
  z
    .string()
    .uuid()
    .transform((id) => [id]),
  z.array(z.string().uuid()).min(SINGLE_DEVICE),
]);

/** A chosen device replaces the page's device, exactly as if the user had selected it there. */
export function choiceContext(
  choice: QuestionChoice,
  context: Record<string, unknown>,
): Record<string, unknown> {
  const devices = choice.bindings
    .filter(({ field, binding }) => DEVICE_FIELDS.has(field) && binding.kind === LITERAL_BINDING)
    .flatMap(({ binding }) => DeviceIdsSchema.safeParse(binding.value).data ?? []);
  if (!devices.length) return context;
  const { deviceId: _device, deviceIds: _devices, ...rest } = context;
  return devices.length === SINGLE_DEVICE
    ? { ...rest, deviceId: devices[0] }
    : { ...rest, deviceIds: devices };
}
