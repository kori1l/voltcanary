import { z } from "zod";
import { canonicalGuidSchema } from "../shared/protocolSchemas";
import { t } from "../i18n";

export const MlModelStatus = {
  CANDIDATE: "CANDIDATE",
  APPROVED: "APPROVED",
  ACTIVE: "ACTIVE",
  REJECTED: "REJECTED",
  ARCHIVED: "ARCHIVED",
  DELETED: "DELETED",
} as const;
export type MlModelStatus = (typeof MlModelStatus)[keyof typeof MlModelStatus];
export const MlModelFamily = {
  ANOMALY_DETECTION: "ANOMALY_DETECTION",
  DEGRADATION_SCORING: "DEGRADATION_SCORING",
  FAILURE_PREDICTION: "FAILURE_PREDICTION",
  FORECASTING: "FORECASTING",
} as const;
export type MlModelFamily = (typeof MlModelFamily)[keyof typeof MlModelFamily];

export const MlModelOrigin = {
  TRAINED: "TRAINED",
  DEMO: "DEMO",
  SYSTEM_HEURISTIC: "SYSTEM_HEURISTIC",
} as const;
export type MlModelOrigin = (typeof MlModelOrigin)[keyof typeof MlModelOrigin];

export const mlModelVersionSchema = z
  .object({
    id: canonicalGuidSchema,
    accountId: canonicalGuidSchema.nullable(),
    modelKey: z.string(),
    version: z.int32().positive(),
    family: z.enum(MlModelFamily),
    algorithm: z.string(),
    status: z.enum(MlModelStatus),
    trainingRunId: canonicalGuidSchema.nullable(),
    datasetVersionId: canonicalGuidSchema.nullable(),
    featureSnapshotId: canonicalGuidSchema.nullable(),
    featureSchemaHash: z.string().nullable(),
    artifactUri: z.string().nullable(),
    artifactManifestUri: z.string().nullable(),
    artifactHash: z.string().nullable(),
    artifactSizeBytes: z.number().int().nonnegative().nullable(),
    compatibleDeviceTypes: z.array(z.string()),
    supportedMetrics: z.array(z.string()),
    evaluationMetrics: z.record(z.string(), z.unknown()),
    modelOrigin: z.enum(MlModelOrigin),
    demoModel: z.boolean(),
    systemHeuristic: z.boolean(),
    approvedBy: canonicalGuidSchema.nullable(),
    approvedAt: z.iso.datetime().nullable(),
    createdAt: z.iso.datetime(),
  })
  .refine(
    (model) =>
      model.modelOrigin ===
      (model.demoModel
        ? MlModelOrigin.DEMO
        : model.systemHeuristic
          ? MlModelOrigin.SYSTEM_HEURISTIC
          : MlModelOrigin.TRAINED),
    { path: ["modelOrigin"], message: "Inconsistent model provenance" },
  );

export type MlModelVersion = z.infer<typeof mlModelVersionSchema>;

export function parseMlModelResponse<T>(schema: z.ZodType<T>, value: unknown): T {
  const result = schema.safeParse(value);
  if (!result.success) throw new Error(t("analytics.modelMetadataInvalidResponse"));
  return result.data;
}
