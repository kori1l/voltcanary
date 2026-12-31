import type { TelemetryChart } from "../../../telemetry/telemetryApi";
export const MetricStatus = {
  NORMAL: "normal",
  WARNING: "warning",
  CRITICAL: "critical",
  STALE: "stale",
  NO_DATA: "no_data",
} as const;
export type MetricStatus = (typeof MetricStatus)[keyof typeof MetricStatus];
export type MetricKind = "gauge" | "counter" | "accumulator" | "signal";
export type TelemetrySampleQuality = "good" | "partial" | "bad";
export const EventSeverity = {
  INFO: "info",
  WARNING: "warning",
  CRITICAL: "critical",
} as const;
export type EventSeverity = (typeof EventSeverity)[keyof typeof EventSeverity];
export const TelemetryEventType = {
  THRESHOLD_EXCEEDED: "threshold_exceeded",
  SPIKE_DETECTED: "spike_detected",
  RETURNED_TO_NORMAL: "returned_to_normal",
  DATA_GAP: "data_gap",
  DEVICE_OFFLINE: "device_offline",
  CUSTOM: "custom",
} as const;
export type TelemetryEventType = (typeof TelemetryEventType)[keyof typeof TelemetryEventType];

export interface MetricDefinition {
  id: string;
  key: string;
  name: string;
  unit: string;
  kind: MetricKind;
  description?: string;
  defaultVisible: boolean;
  order: number;
}

export interface TelemetrySample {
  timestamp: string;
  metricKey: string;
  value: number | null;
  quality?: TelemetrySampleQuality;
}

export interface MetricStatistics {
  latest: number | null;
  min: number | null;
  max: number | null;
  avg: number | null;
  median?: number | null;
  p95?: number | null;
  p99?: number | null;
  samplesCount: number;
  missingSamplesCount?: number;
  anomaliesCount: number;
  alertsCount: number;
}

export interface MetricThreshold {
  metricKey: string;
  normalMin?: number;
  normalMax?: number;
  warningMin?: number;
  warningMax?: number;
  criticalMin?: number;
  criticalMax?: number;
  spikeThreshold?: number;
  spikeDurationSec?: number;
}

export interface TelemetryEvent {
  id: string;
  timestamp: string;
  endTimestamp?: string;
  type: TelemetryEventType;
  severity: EventSeverity;
  metricKey?: string;
  title: string;
  description?: string;
  value?: number;
  threshold?: number;
}

export interface DeviceHealth {
  status: MetricStatus;
  reason: string;
  lastSampleAt: string | null;
  dataQuality: "good" | "partial" | "bad" | "unknown";
  activeAlertsCount: number;
}

export interface TelemetryMetricOverview {
  evidence?: TelemetryChart;
  definition: MetricDefinition;
  status: MetricStatus;
  statistics: MetricStatistics;
  threshold?: MetricThreshold;
  series: TelemetrySample[];
  conclusion: string;
}

export interface TelemetryOverviewResponse {
  deviceId: string;
  range: {
    from: string;
    to: string;
    preset: "15m" | "1h" | "6h" | "24h" | "7d" | "custom";
  };
  health: DeviceHealth;
  metrics: TelemetryMetricOverview[];
  events: TelemetryEvent[];
}

/** How a signal changed around an event. */
export const SignalTrend = {
  INCREASED: "increased",
  DECREASED: "decreased",
  STABLE: "stable",
  UNKNOWN: "unknown",
} as const;
export type SignalTrend = (typeof SignalTrend)[keyof typeof SignalTrend];

export interface RelatedSignal {
  metricKey: string;
  name: string;
  correlation: SignalTrend;
  note: string;
}

export interface MetricDetailResponse {
  evidence?: TelemetryChart;
  deviceId: string;
  metric: MetricDefinition;
  status: MetricStatus;
  statistics: MetricStatistics;
  threshold?: MetricThreshold;
  series: TelemetrySample[];
  events: TelemetryEvent[];
  relatedSignals: RelatedSignal[];
  analysis?: {
    summary: string;
    possibleCause?: string;
    recommendedAction?: string;
  };
}
