import { AlertSeverity } from "./alertRuleContract";

const severitiesFromLowest: readonly string[] = [
  AlertSeverity.INFO,
  AlertSeverity.WARNING,
  AlertSeverity.HIGH,
  AlertSeverity.CRITICAL,
];

/** A higher rank is more urgent; an unknown severity ranks below all known ones. */
export const severityRank = (severity: string) =>
  severitiesFromLowest.indexOf(severity.toUpperCase());
