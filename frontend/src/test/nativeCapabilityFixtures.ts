import type { z } from "zod";
import type {
  nativeQueryCapabilitiesSchema,
  DatasetCapabilities,
} from "../features/native-data/nativeCapabilityContract";
import { sharingIds } from "./nativeSharingFixtures";

export const queryCapabilityFixture = {
  profile: "native-live-sql-1",
  order: "SYSTEM_RECORD_ID",
  maxOrderFields: 1,
  maxPageRows: 100,
  filterIndexesRequired: true,
  referenceConstants: false,
  readModes: ["LIVE", "SNAPSHOT"],
  snapshot: { maxRows: 256, maxBytes: 524288, ttlSeconds: 600 },
  methods: ["eq", "ne", "lt", "le", "gt", "ge", "and", "or", "not", "is_null", "is_known"],
  predicateFieldTypes: ["BOOLEAN", "INT64", "DECIMAL", "DATE", "INSTANT", "DURATION"],
  equalityOnlyFieldTypes: ["TEXT", "ENUM", "REF"],
} satisfies z.input<typeof nativeQueryCapabilitiesSchema>;
export const datasetCapabilityFixture: DatasetCapabilities = {
  profile: "dataset-actions-1",
  datasetId: sharingIds.dataset,
  schemaRevision: 1,
  generation: sharingIds.generation,
  sourceMode: "NATIVE",
  actions: ["QUERY", "INSERT", "UPDATE", "DELETE", "MIGRATE", "SHARE", "DASHBOARD"],
  unavailableReasons: {},
};
