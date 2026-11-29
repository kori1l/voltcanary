import { t } from "../i18n";

import { useTranslation } from "react-i18next";
import { TimezoneNote } from "../components/TimeDisplay";
export interface MaintenanceDraft {
  title: string;
  description: string;
  startAt: string;
  endAt: string;
  suppressAlerts: boolean;
  excludeFromAnalytics: boolean;
  excludeFromMl: boolean;
}
export function validMaintenanceInterval(start: string, end: string) {
  return (
    Number.isFinite(Date.parse(start)) &&
    Number.isFinite(Date.parse(end)) &&
    Date.parse(end) > Date.parse(start)
  );
}
export function maintenanceImpact(
  draft: Pick<MaintenanceDraft, "suppressAlerts" | "excludeFromAnalytics" | "excludeFromMl">,
) {
  return t("maintenance.valueValueValueAppliesOnlyToSelectedDevicesAnd", {
    value0: draft.suppressAlerts
      ? t("maintenance.alertsSuppressed")
      : t("maintenance.alertsRemainEnabled"),
    value1: draft.excludeFromAnalytics
      ? "samples excluded from analytics"
      : "samples included in analytics",
    value2: draft.excludeFromMl ? "samples excluded from ML" : "samples included in ML",
  });
}
export function MaintenanceFields({
  draft,
  onChange,
}: {
  draft: MaintenanceDraft;
  onChange: (update: Partial<MaintenanceDraft>) => void;
}) {
  const { t } = useTranslation();
  const valid = validMaintenanceInterval(draft.startAt, draft.endAt);
  return (
    <div className="form-stack">
      <TimezoneNote />
      <div className="form-grid-two">
        <label>
          {t("features.title")}{" "}
          <input
            required
            value={draft.title}
            onChange={(event) => onChange({ title: event.target.value })}
          />
        </label>
        <label>
          {t("features.description")}{" "}
          <input
            value={draft.description}
            onChange={(event) => onChange({ description: event.target.value })}
          />
        </label>
        <label>
          {t("devices.start")}{" "}
          <input
            type="datetime-local"
            step="1"
            required
            value={draft.startAt}
            onChange={(event) => onChange({ startAt: event.target.value })}
          />
        </label>
        <label>
          {t("features.end")}{" "}
          <input
            type="datetime-local"
            step="1"
            required
            value={draft.endAt}
            aria-invalid={!valid}
            onChange={(event) => onChange({ endAt: event.target.value })}
          />
        </label>
      </div>
      {!valid ? (
        <p className="error-message" role="alert">
          {t("maintenance.maintenanceEndMustBeAfterStart")}
        </p>
      ) : Date.parse(draft.startAt) < Date.now() ? (
        <p className="status-note">
          {t("maintenance.thisIntervalStartsInThePastReviewTheDatesBefore")}
        </p>
      ) : null}
      <fieldset>
        <legend>{t("maintenance.downstreamImpact")}</legend>
        {(
          [
            ["suppressAlerts", "Suppress alerts"],
            ["excludeFromAnalytics", "Exclude analytics"],
            ["excludeFromMl", "Exclude ML"],
          ] as const
        ).map(([key, label]) => (
          <label className="checkbox-row" key={key}>
            <input
              type="checkbox"
              checked={draft[key]}
              onChange={(event) => onChange({ [key]: event.target.checked })}
            />
            {label}
          </label>
        ))}
      </fieldset>
      <p className="status-note">{maintenanceImpact(draft)}</p>
    </div>
  );
}
