import { z } from "zod";
import { t } from "../../i18n";
import { canonicalGuidSchema, sha256DigestSchema } from "../../shared/protocolSchemas";
import { nativePointSchema, nativeIntegerTextSchema } from "./nativeLiteralContract";
import { nativePointInputSchema } from "./nativeCellDraft";

export const circlePolicy = {
  pageRows: 25,
  maximumRevision: 128,
  uncreatedRevision: 0,
  revisionStep: 1,
  maximumRadiusMetres: 20_100_000n,
  maximumRadiusCharacters: 32,
  radiusDecimalPlaces: 12,
  maximumDependencies: 500,
} as const;
export const CIRCLE_RADIUS_PATTERN = `(?:0|[1-9][0-9]*)(?:[.][0-9]{1,${circlePolicy.radiusDecimalPlaces}})?`;
const DECIMAL_RADIX = 10n;
const radiusTextSchema = z
  .string()
  .max(circlePolicy.maximumRadiusCharacters)
  .regex(new RegExp(`^${CIRCLE_RADIUS_PATTERN}$`))
  .pipe(
    z.string().refine((value) => {
      const [whole, fraction = ""] = value.split(".");
      const unscaled = BigInt(whole + fraction);
      const bound = circlePolicy.maximumRadiusMetres * DECIMAL_RADIX ** BigInt(fraction.length);
      return unscaled > 0n && unscaled <= bound;
    }),
  );
function canonicalRadius(value: string): string {
  return value.replace(/(\.\d*?)0+$/, "$1").replace(/\.$/, "");
}
const radiusInputSchema = radiusTextSchema.transform(canonicalRadius);
const radiusWireSchema = radiusTextSchema.refine((value) => canonicalRadius(value) === value);
const longitude = nativePointSchema.shape.longitude.transform((value) => (value === 0 ? 0 : value));
const latitude = nativePointSchema.shape.latitude.transform((value) => (value === 0 ? 0 : value));
export const circleGeometrySchema = z
  .object({ longitude, latitude, radiusMetres: radiusWireSchema })
  .strict();
export type CircleGeometry = z.infer<typeof circleGeometrySchema>;
export const circleGeometryInputSchema = z
  .object({ longitude, latitude, radiusMetres: radiusInputSchema })
  .strict();
export const circleDraftSchema = z
  .object({ point: nativePointInputSchema, radiusMetres: radiusInputSchema })
  .transform((value) => ({ ...value.point, radiusMetres: value.radiusMetres }))
  .pipe(circleGeometryInputSchema);
const revisionSchema = z.number().int().positive().max(circlePolicy.maximumRevision);
const expectedRevisionSchema = z
  .number()
  .int()
  .nonnegative()
  .max(circlePolicy.maximumRevision - circlePolicy.revisionStep);
const requestIdSchema = z.guid().transform((value) => value.toLowerCase());
export function circleRequestId(value: string): string {
  const result = requestIdSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeCircle.invalidRequest"));
  return result.data;
}
export const circleRevisionSchema = z
  .object({
    id: canonicalGuidSchema,
    accountId: canonicalGuidSchema,
    revision: revisionSchema,
    geometry: circleGeometrySchema,
    digest: sha256DigestSchema,
  })
  .strict();
export type CircleRevision = z.infer<typeof circleRevisionSchema>;
export const circlePageSchema = z
  .object({
    items: z.array(circleRevisionSchema).max(circlePolicy.pageRows),
    nextAfter: canonicalGuidSchema.nullable(),
  })
  .strict()
  .refine(
    (page) =>
      new Set(page.items.map((item) => item.id)).size === page.items.length &&
      (page.nextAfter === null ||
        (page.items.length === circlePolicy.pageRows &&
          page.items[page.items.length - 1]?.id === page.nextAfter)),
  );

export function parseCirclePage(value: unknown) {
  const result = circlePageSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeCircle.invalidResponse"));
  return result.data;
}
export function circleWriteGeometry(value: unknown): CircleGeometry {
  const result = circleGeometryInputSchema.safeParse(value);
  if (!result.success) throw new Error(t("nativeCircle.invalidGeometry"));
  return result.data;
}

export const circleDependencyKindSchema = z.enum(["RULE_BUNDLE", "RULE_DEPLOYMENT"]);
export const CircleDependencyKind = circleDependencyKindSchema.enum;
/** Discovery emits only these deployment states, not the complete deployment lifecycle. */
export const circleDependencyStateSchema = z.enum(["ACTIVE", "STAGED"]);
// Deployment revision zero is a valid staged owner revision, unlike row recordVersion.
export const circleDependencyRevisionSchema = nativeIntegerTextSchema.pipe(
  z.string().refine((value) => BigInt(value) >= 0n),
);
export const circleDependencyStateLabels = {
  ACTIVE: "nativeCircle.active",
  STAGED: "nativeCircle.staged",
} as const;
const bundleIdentity = {
  id: canonicalGuidSchema,
  bundleId: canonicalGuidSchema,
  bundleDigest: sha256DigestSchema,
};
export const circleDependencySchema = z.discriminatedUnion("kind", [
  z
    .object({
      ...bundleIdentity,
      kind: z.literal(CircleDependencyKind.RULE_BUNDLE),
      blocking: z.literal(false),
      ruleId: z.never().optional(),
      state: z.never().optional(),
      revision: z.never().optional(),
    })
    .strict()
    .refine((value) => value.id === value.bundleId),
  z
    .object({
      ...bundleIdentity,
      kind: z.literal(CircleDependencyKind.RULE_DEPLOYMENT),
      blocking: z.literal(true),
      ruleId: canonicalGuidSchema,
      state: circleDependencyStateSchema,
      revision: circleDependencyRevisionSchema,
    })
    .strict(),
]);
export type CircleDependency = z.infer<typeof circleDependencySchema>;
export const circleImpactSchema = z
  .object({
    owner: z.literal("analytics"),
    circleId: canonicalGuidSchema,
    revision: revisionSchema,
    complete: z.literal(true),
    cutDigest: sha256DigestSchema,
    dependencies: z.array(circleDependencySchema).max(circlePolicy.maximumDependencies),
  })
  .strict()
  .refine(
    (value) =>
      new Set(value.dependencies.map((item) => JSON.stringify([item.kind, item.id]))).size ===
      value.dependencies.length,
  );
export const CircleReviewCommand = { SAVE: "save", INSPECT: "inspect" } as const;
export type CircleReviewCommand = (typeof CircleReviewCommand)[keyof typeof CircleReviewCommand];

export function circleRequestIdentity(id: string, revision: number, writing = false) {
  const parsedId = requestIdSchema.safeParse(id);
  const parsedRevision = (writing ? expectedRevisionSchema : revisionSchema).safeParse(revision);
  if (!parsedId.success || !parsedRevision.success)
    throw new Error(t("nativeCircle.invalidRequest"));
  return { id: parsedId.data, revision: parsedRevision.data };
}
export function parseCircleRevision(
  value: unknown,
  id: string,
  revision: number,
  geometry?: CircleGeometry,
) {
  const result = circleRevisionSchema
    .refine(
      (circle) =>
        circle.id === id &&
        circle.revision === revision &&
        (!geometry ||
          (circle.geometry.longitude === geometry.longitude &&
            circle.geometry.latitude === geometry.latitude &&
            circle.geometry.radiusMetres === geometry.radiusMetres)),
    )
    .safeParse(value);
  if (!result.success) throw new Error(t("nativeCircle.invalidResponse"));
  return result.data;
}
export function parseCircleImpact(value: unknown, id: string, revision: number) {
  const result = circleImpactSchema
    .refine((impact) => impact.circleId === id && impact.revision === revision)
    .safeParse(value);
  if (!result.success)
    throw new Error(t("features.dependenciesCouldNotBeVerifiedForThisZoneRevision"));
  return result.data;
}
