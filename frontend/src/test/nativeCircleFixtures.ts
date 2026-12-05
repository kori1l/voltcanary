import type { CircleRevision } from "../features/native-data/nativeCircleContract";
import type { z } from "zod";
import type { circleImpactSchema } from "../features/native-data/nativeCircleContract";

export const circleIds = {
  circle: "3803f3f1-dee5-4787-851b-37d599617adf",
  account: "00000000-0000-0000-0000-000000000101",
  bundle: "00000000-0000-0000-0000-000000000102",
  deployment: "00000000-0000-0000-0000-000000000103",
  rule: "00000000-0000-0000-0000-000000000104",
};
export const circleRevisionFixture: CircleRevision = {
  id: circleIds.circle,
  accountId: circleIds.account,
  revision: 1,
  geometry: { longitude: 24, latitude: 60, radiusMetres: "100" },
  digest: "a".repeat(64),
};
export const circleImpactFixture: z.infer<typeof circleImpactSchema> = {
  owner: "analytics",
  circleId: circleIds.circle,
  revision: 1,
  complete: true,
  cutDigest: "b".repeat(64),
  dependencies: [
    {
      id: circleIds.deployment,
      kind: "RULE_DEPLOYMENT",
      bundleId: circleIds.bundle,
      bundleDigest: "c".repeat(64),
      blocking: true,
      ruleId: circleIds.rule,
      state: "ACTIVE",
      revision: "1",
    },
  ],
};
