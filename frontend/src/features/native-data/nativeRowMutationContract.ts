import { z } from "zod";
import { t } from "../../i18n";
export const rowMutationOperationSchema = z.enum(["INSERT", "UPDATE", "DELETE"]);
export const RowMutationOperation = rowMutationOperationSchema.enum;
export type RowMutationOperation = z.infer<typeof rowMutationOperationSchema>;
export const rowMutationTitles = {
  INSERT: "features.addRow",
  UPDATE: "features.editRow",
  DELETE: "features.deleteRow",
} as const satisfies Record<RowMutationOperation, string>;
export function parseRowMutationOperation(value: unknown): RowMutationOperation {
  const result = rowMutationOperationSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeReview.invalidMutationRequest"));
  return result.data;
}
