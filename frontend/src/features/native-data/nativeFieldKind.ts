import { z } from "zod";

export const nativeFieldKindSchema = z.enum([
  "TEXT",
  "BOOLEAN",
  "INT64",
  "DECIMAL",
  "DATE",
  "INSTANT",
  "DURATION",
  "ENUM",
  "REF",
  "INTERVAL",
  "POINT",
]);
export const NativeFieldKind = nativeFieldKindSchema.enum;
export type NativeFieldKind = z.infer<typeof nativeFieldKindSchema>;
