import { NativeFieldKind } from "./nativeFieldKind";
import { z } from "zod";
import { canonicalGuidSchema } from "../../shared/protocolSchemas";

export const referenceResourceKindSchema = z.enum([
  "DEVICE",
  "SOURCE",
  "LOCATION",
  "VARIABLE",
  "SCHEDULE",
  "OPERATIONAL_FACT",
  "SPATIAL_FEATURE",
]);
export const ReferenceResourceKind = referenceResourceKindSchema.enum;
export type ReferenceResourceKind = z.infer<typeof referenceResourceKindSchema>;
export const referenceTargetKindSchema = z.enum(["DATASET", "RESOURCE"]);
export const ReferenceTargetKind = referenceTargetKindSchema.enum;
const datasetTargetSchema = z
  .object({
    kind: z.literal(ReferenceTargetKind.DATASET),
    datasetId: canonicalGuidSchema,
  })
  .strict();
const resourceTargetSchema = z
  .object({
    kind: z.literal(ReferenceTargetKind.RESOURCE),
    resourceKind: referenceResourceKindSchema,
  })
  .strict();
export const referenceTargetSchema = z.discriminatedUnion("kind", [
  datasetTargetSchema,
  resourceTargetSchema,
]);
export type ReferenceTarget = z.infer<typeof referenceTargetSchema>;
export const DraftReferenceKind = { SELF: "SELF" } as const;
const draftReferenceSchema = z.discriminatedUnion("kind", [
  datasetTargetSchema,
  resourceTargetSchema,
  z.object({ kind: z.literal(DraftReferenceKind.SELF) }).strict(),
]);
export type DraftReference = z.infer<typeof draftReferenceSchema>;

export function referenceSelection(target: DraftReference | undefined): string {
  return target ? JSON.stringify(target) : "";
}
export function parseReferenceSelection(value: string): DraftReference | undefined {
  try {
    const parsed = draftReferenceSchema.safeParse(JSON.parse(value));
    return parsed.success ? parsed.data : undefined;
  } catch {
    return undefined;
  }
}

// Registry order and advertised subsets belong to the server; this schema only admits known kinds.
const registryTargetSchema = z.object({
  properties: z
    .object({ resourceKind: z.object({ enum: z.array(referenceResourceKindSchema) }).optional() })
    .optional(),
});
const registryFieldSchema = z.object({
  properties: z
    .object({
      type: z.object({ const: z.string().optional() }).optional(),
      target: z.object({ oneOf: z.array(registryTargetSchema).optional() }).optional(),
    })
    .optional(),
});
const registryCollectionSchema = z.object({
  properties: z
    .object({
      fields: z
        .object({ items: z.object({ oneOf: z.array(registryFieldSchema).optional() }).optional() })
        .optional(),
    })
    .optional(),
});
export function advertisedReferenceKinds(collection: unknown): ReferenceResourceKind[] {
  const parsed = registryCollectionSchema.safeParse(collection);
  if (!parsed.success) return [];
  const field = parsed.data.properties?.fields?.items?.oneOf?.find(
    (item) => item.properties?.type?.const === NativeFieldKind.REF,
  );
  return (
    field?.properties?.target?.oneOf?.find((target) => target.properties?.resourceKind)?.properties
      ?.resourceKind?.enum ?? []
  );
}

export const referenceResourceLabels = {
  DEVICE: "nativeReference.devices",
  SOURCE: "nativeReference.sources",
  LOCATION: "nativeReference.locations",
  VARIABLE: "nativeReference.variables",
  SCHEDULE: "nativeReference.schedules",
  OPERATIONAL_FACT: "nativeReference.operationalFacts",
  SPATIAL_FEATURE: "nativeReference.spatialFeatures",
} as const satisfies Record<ReferenceResourceKind, string>;
