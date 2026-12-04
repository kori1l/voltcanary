import { formatMaintenanceStatus } from "./calendarPresentation";
import { MaintenanceOperationStatus } from "./maintenanceApi";
import { useTranslation } from "react-i18next";
import { MaintenanceOperation } from "./maintenanceApi";
import { formatShortDateTime } from "./calendarPresentation";

export function MaintenanceAgenda({
  operations,
  selectedOperationId,
  onSelect,
  onCancel,
  onFinish,
  isBusy,
}: {
  operations: MaintenanceOperation[];
  selectedOperationId: string | null;
  onSelect: (operationId: string) => void;
  onCancel: (operation: MaintenanceOperation) => void;
  onFinish: (operation: MaintenanceOperation) => void;
  isBusy: boolean;
}) {
  const { t } = useTranslation();
  if (operations.length === 0) {
    return (
      <div className="empty-state">
        <strong>{t("maintenance.noMaintenanceOperationsInThisRange")}</strong>
        <span>{t("maintenance.scheduleMaintenanceOrMoveToAnotherRange")}</span>
      </div>
    );
  }

  return (
    <div className="maintenance-agenda">
      <div className="maintenance-agenda-head">
        <span>{t("devices.status")}</span>
        <span>{t("features.title")}</span>
        <span>{t("app.devices2")}</span>
        <span>{t("maintenance.window")}</span>
        <span>{t("features.policies")}</span>
        <span>{t("features.actions")}</span>
      </div>
      {operations.map((operation) => (
        <article
          className={`maintenance-agenda-row${operation.id === selectedOperationId ? " maintenance-agenda-row-selected" : ""}`}
          key={operation.id}
        >
          <span className={`status-pill status-pill-${operation.status.toLowerCase()}`}>
            {formatMaintenanceStatus(operation.status)}
          </span>
          <strong>{operation.title}</strong>
          <span>{operation.devices.map((device) => device.deviceName).join(", ")}</span>
          <span>
            {formatShortDateTime(operation.startAt)} - {formatShortDateTime(operation.endAt)}
          </span>
          <span className="maintenance-policy-pills">
            {operation.suppressAlerts ? <i>{t("app.alerts2")}</i> : null}
            {operation.excludeFromAnalytics ? <i>{t("devices.analytics2")}</i> : null}
            {operation.excludeFromMl ? <i>{t("maintenance.ml")}</i> : null}
          </span>
          <span className="maintenance-agenda-actions">
            <button
              className="ghost-button"
              type="button"
              aria-label={t("maintenance.openMaintenanceValue", { value0: operation.title })}
              onClick={() => onSelect(operation.id)}
            >
              {t("devices.open")}
            </button>
            {operation.status === MaintenanceOperationStatus.ACTIVE ? (
              <button
                className="ghost-button"
                type="button"
                aria-label={t("maintenance.finishMaintenanceValueNow", { value0: operation.title })}
                onClick={() => void onFinish(operation)}
                disabled={isBusy}
              >
                {t("devices.finishNow")}
              </button>
            ) : null}
            {operation.status === MaintenanceOperationStatus.ACTIVE ||
            operation.status === MaintenanceOperationStatus.SCHEDULED ? (
              <button
                className="ghost-button"
                type="button"
                aria-label={t("maintenance.cancelMaintenanceValue", { value0: operation.title })}
                onClick={() => void onCancel(operation)}
                disabled={isBusy}
              >
                {t("components.cancel")}
              </button>
            ) : null}
          </span>
        </article>
      ))}
    </div>
  );
}
