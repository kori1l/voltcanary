import { MlLifecycleStatusFilter, mlLifecycleStatusFilterSchema } from "./mlLifecycleContract";

/** Lifecycle operations of ML records; the values are the path segments of the API. */
export const MlLifecycleAction = {
  ARCHIVE: "archive",
  DELETE: "delete",
  DISABLE: "disable",
  APPROVE: "approve",
  REJECT: "reject",
} as const;
export type MlLifecycleAction = (typeof MlLifecycleAction)[keyof typeof MlLifecycleAction];
export type MlArchiveOrDelete = typeof MlLifecycleAction.ARCHIVE | typeof MlLifecycleAction.DELETE;

export interface MlLifecycleActionRequest {
  reason: string;
  force?: boolean;
}

export interface MlLifecycleImpact {
  action: string;
  blocked: boolean;
  message: string;
  dependencies: Array<{
    type: string;
    id: string;
    details?: Record<string, unknown>;
  }>;
}

/** Query string for a lifecycle filter; the default filter is left out of the address. */
export function statusFilterQuery(
  statusFilter: MlLifecycleStatusFilter = MlLifecycleStatusFilter.DEFAULT,
) {
  const filter = mlLifecycleStatusFilterSchema.parse(statusFilter);
  return filter === MlLifecycleStatusFilter.DEFAULT
    ? ""
    : `?statusFilter=${encodeURIComponent(filter)}`;
}
