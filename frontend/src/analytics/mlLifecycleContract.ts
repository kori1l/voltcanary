import { ALL_FILTER } from "../shared/filterValues";
import { z } from "zod";

/** Inventory selection, independent of dataset, training, model and policy status sets. */
export const MlLifecycleStatusFilter = {
  DEFAULT: "default",
  ACTIVE: "active",
  FAILED: "failed",
  ARCHIVED: "archived",
  DELETED: "deleted",
  ALL: ALL_FILTER,
} as const;
export type MlLifecycleStatusFilter =
  (typeof MlLifecycleStatusFilter)[keyof typeof MlLifecycleStatusFilter];
export const mlLifecycleStatusFilterSchema = z.enum(MlLifecycleStatusFilter);
export const lifecycleStatusFilters = Object.values(MlLifecycleStatusFilter);

export const MlSnapshotLifecycleStatus = {
  ACTIVE: "ACTIVE",
  ARCHIVED: "ARCHIVED",
  DELETED: "DELETED",
} as const;
export type MlSnapshotLifecycleStatus =
  (typeof MlSnapshotLifecycleStatus)[keyof typeof MlSnapshotLifecycleStatus];
