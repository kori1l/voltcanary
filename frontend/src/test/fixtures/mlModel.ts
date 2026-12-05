import {
  MlModelFamily,
  MlModelOrigin,
  MlModelStatus,
  type MlModelVersion,
} from "../../analytics/mlModelContract";

export function mlModelFixture(overrides: Partial<MlModelVersion> = {}): MlModelVersion {
  return {
    id: "00000000-0000-0000-0000-000000000001",
    accountId: "00000000-0000-0000-0000-000000000002",
    modelKey: "power-anomaly",
    version: 1,
    family: MlModelFamily.ANOMALY_DETECTION,
    algorithm: "ISOLATION_FOREST",
    status: MlModelStatus.APPROVED,
    trainingRunId: "00000000-0000-0000-0000-000000000003",
    datasetVersionId: null,
    featureSnapshotId: null,
    featureSchemaHash: null,
    artifactUri: null,
    artifactManifestUri: null,
    artifactHash: null,
    artifactSizeBytes: null,
    compatibleDeviceTypes: ["FRIDGE"],
    supportedMetrics: ["power"],
    evaluationMetrics: {},
    modelOrigin: MlModelOrigin.TRAINED,
    demoModel: false,
    systemHeuristic: false,
    approvedBy: null,
    approvedAt: null,
    createdAt: "2026-12-05T00:00:00Z",
    ...overrides,
  };
}
