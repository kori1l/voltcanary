import {
  capabilityValueTypeSchema,
  type CapabilityValueType,
} from "../../../dashboards/dashboardCapabilityContract";
import {
  capabilityObservationStateSchema,
  capabilitySourceFreshnessSchema,
  capabilityHistoryStateSchema,
  type CapabilityObservationState,
  type CapabilitySourceFreshness,
  type CapabilityHistoryState,
} from "../../../dashboards/dashboardCapabilityContract";
import {
  CapabilityPeriod,
  dashboardDataFamilySchema,
  capabilityPurposeSchema,
  capabilityReadinessSchema,
  type DashboardDataFamily,
  type CapabilityPurpose,
  type CapabilityReadiness,
} from "../../../dashboards/dashboardCapabilityContract";
import { apiRequest } from "../../../api/client";

export interface DashboardDataChoice {
  choiceId: string;
  deviceId: string;
  sourceId: string | null;
  externalSourceId: string | null;
  family: DashboardDataFamily;
  key: string | null;
  label: string;
  valueType: CapabilityValueType;
  unit: string;
  currentStatus: CapabilityObservationState;
  sourceFreshness: CapabilitySourceFreshness;
  historyStatus: CapabilityHistoryState;
  views: {
    widgetType: string;
    typeVersion: number;
    purpose: CapabilityPurpose;
    visualizations: string[];
    readiness: CapabilityReadiness;
    requirements: string[];
  }[];
}
export function dashboardCapabilities(deviceIds: string[], signal?: AbortSignal) {
  return apiRequest<{
    descriptorVersion: number;
    snapshotId: string;
    choices: DashboardDataChoice[];
    diagnostics: { code: string; message: string }[];
  }>("/dashboards/composition/capabilities", {
    method: "POST",
    body: JSON.stringify({ deviceIds, period: CapabilityPeriod.LAST_1_HOUR }),
    signal,
  }).then((result) => ({
    ...result,
    choices: result.choices.map((choice) => ({
      ...choice,
      family: dashboardDataFamilySchema.parse(choice.family),
      valueType: capabilityValueTypeSchema.parse(choice.valueType),
      currentStatus: capabilityObservationStateSchema.parse(choice.currentStatus),
      sourceFreshness: capabilitySourceFreshnessSchema.parse(choice.sourceFreshness),
      historyStatus: capabilityHistoryStateSchema.parse(choice.historyStatus),
      views: choice.views.map((view) => ({
        ...view,
        purpose: capabilityPurposeSchema.parse(view.purpose),
        readiness: capabilityReadinessSchema.parse(view.readiness),
      })),
    })),
  }));
}
