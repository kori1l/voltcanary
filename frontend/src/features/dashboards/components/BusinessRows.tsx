import i18n, { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { type Row, rows } from "../model/evidenceRecords";

export function text(value: unknown) {
  return value === null || value === undefined
    ? t("aiAgent.unavailable")
    : typeof value === "number"
      ? value.toLocaleString(i18n.resolvedLanguage)
      : typeof value === "boolean"
        ? value
          ? t("vehicles.yes")
          : t("vehicles.no")
        : String(value);
}

const labels: Record<string, string> = {
  get deviceIds() {
    return t("features.equipment");
  },
  get deviceId() {
    return t("features.equipment");
  },
  get title() {
    return t("features.title");
  },
  get name() {
    return t("design.name");
  },
  get message() {
    return t("features.description");
  },
  get severity() {
    return t("devices.severity");
  },
  get status() {
    return t("devices.status");
  },
  get level() {
    return t("features.recordedRisk");
  },
  get score() {
    return t("features.riskScore");
  },
  get confidence() {
    return t("features.confidenceNotAccuracy");
  },
  get predictionStatus() {
    return t("features.predictionState");
  },
  get modelFamily() {
    return t("design.modelFamily");
  },
  get horizonDays() {
    return t("design.horizonDays");
  },
  get createdAt() {
    return t("devices.created");
  },
  get measuredAt() {
    return t("features.measured");
  },
  get startAt() {
    return t("features.starts");
  },
  get endAt() {
    return t("features.ends");
  },
  get explanation() {
    return t("features.explanation");
  },
  get suppressAlerts() {
    return t("maintenance.suppressAlerts");
  },
  get excludeFromAnalytics() {
    return t("features.excludeFromAnalytics");
  },
  get excludeFromMl() {
    return t("features.excludeFromMl");
  },
};

function rowText(field: string, value: unknown, names: Map<unknown, unknown>) {
  if (field === "deviceIds" && Array.isArray(value))
    return value.map((id) => text(names.get(id) ?? t("features.unavailableEquipment"))).join(", ");
  if (
    ["createdAt", "measuredAt", "startAt", "endAt"].includes(field) &&
    typeof value === "string" &&
    Number.isFinite(Date.parse(value))
  )
    return new Date(value).toLocaleString(i18n.resolvedLanguage);
  return text(value);
}

export function BusinessRows({
  source,
  devices,
  widget,
}: {
  source: Row;
  devices: Row[];
  widget: DashboardWidget;
}) {
  const { t } = useTranslation();
  const data = rows(source.rows);
  const fields = Object.keys(labels).filter(
    (key) =>
      !(
        widget.presentation.showRecordTime === false && ["measuredAt", "createdAt"].includes(key)
      ) &&
      !(
        widget.presentation.showMaintenanceFlags === false &&
        ["suppressAlerts", "excludeFromAnalytics", "excludeFromMl"].includes(key)
      ) &&
      data.some((row) => Object.prototype.hasOwnProperty.call(row, key)),
  );
  const names = new Map(devices.map((device) => [device.id, device.name]));
  return (
    <>
      <p>
        <Trans
          i18nKey="features.recordedEntries2"
          values={{
            value0: text(source.total ?? data.length),
            value1: source.hasNext
              ? ` · ${t("features.showingValueOpenTheFullWorkingViewForMore", { value0: data.length })}`
              : "",
          }}
        />
      </p>
      {data.length ? (
        <div
          className="dashboard-table-scroll"
          role="region"
          aria-label={t("features.recordedWorkingEntries")}
          tabIndex={0}
        >
          <table>
            <thead>
              <tr>
                {fields.map((field) => (
                  <th key={field}>{labels[field]}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.map((row, index) => (
                <tr key={index}>
                  {fields.map((field) => (
                    <td key={field}>
                      {field === "deviceId"
                        ? text(names.get(row[field]) ?? t("features.unavailableEquipment"))
                        : rowText(field, row[field], names)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p>{t("features.noRecordedEntriesForThisSelection")}</p>
      )}
    </>
  );
}
