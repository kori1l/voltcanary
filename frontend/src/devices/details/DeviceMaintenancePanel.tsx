import { codeLabel } from "../../shared/codeLabel";
import { isOneOf } from "../../shared/valueMembership";
import { MaintenanceStatus } from "../../maintenance/maintenanceContract";
import { MaintenanceWindowStatus } from "../devicesApi";
import { Trans, useTranslation } from "react-i18next";
import { useDeviceMaintenanceActions } from "./useDeviceMaintenanceActions";
import {
  MaintenanceDraft,
  MaintenanceFields,
  validMaintenanceInterval,
} from "../../maintenance/MaintenanceFields";
import { TimeDisplay } from "../../components/TimeDisplay";

export function DeviceMaintenancePanel({
  workspace,
}: {
  workspace: ReturnType<typeof useDeviceMaintenanceActions>;
}) {
  const { t } = useTranslation();
  const draft: MaintenanceDraft = {
    title: workspace.maintenanceTitle,
    description: workspace.maintenanceDescription,
    startAt: workspace.maintenanceStartAt,
    endAt: workspace.maintenanceEndAt,
    suppressAlerts: workspace.maintenanceSuppressAlerts,
    excludeFromAnalytics: workspace.maintenanceExcludeAnalytics,
    excludeFromMl: workspace.maintenanceExcludeMl,
  };
  function update(values: Partial<MaintenanceDraft>) {
    if (values.title !== undefined) workspace.setMaintenanceTitle(values.title);
    if (values.description !== undefined) workspace.setMaintenanceDescription(values.description);
    if (values.startAt !== undefined) workspace.setMaintenanceStartAt(values.startAt);
    if (values.endAt !== undefined) workspace.setMaintenanceEndAt(values.endAt);
    if (values.suppressAlerts !== undefined)
      workspace.setMaintenanceSuppressAlerts(values.suppressAlerts);
    if (values.excludeFromAnalytics !== undefined)
      workspace.setMaintenanceExcludeAnalytics(values.excludeFromAnalytics);
    if (values.excludeFromMl !== undefined) workspace.setMaintenanceExcludeMl(values.excludeFromMl);
  }
  return (
    <section className="maintenance-layout">
      {workspace.confirmationDialog}
      <section className="panel">
        <h2>{t("devices.scheduleMaintenanceForThisDevice")}</h2>
        {workspace.maintenanceMessage ? (
          <p className="status-note" role="status">
            {workspace.maintenanceMessage}
          </p>
        ) : null}
        <form
          onSubmit={(event) => {
            event.preventDefault();
            void workspace.submitMaintenanceWindow();
          }}
        >
          <MaintenanceFields draft={draft} onChange={update} />
          <button
            className="primary-button"
            disabled={
              workspace.isMaintenanceBusy || !validMaintenanceInterval(draft.startAt, draft.endAt)
            }
          >
            {t("devices.scheduleMaintenance")}
          </button>
        </form>
      </section>
      <section className="panel">
        <h2>{t("devices.windows")}</h2>
        <button
          className="ghost-button"
          onClick={() => void workspace.refreshMaintenanceWindows()}
          disabled={workspace.isMaintenanceBusy}
        >
          {t("devices.refreshWindows")}
        </button>
        {workspace.sortedMaintenanceWindows.map((window) => (
          <article className="registry-row" key={window.id}>
            <div>
              <strong>{window.title}</strong>
              <span>{codeLabel(window.status)}</span>
              <TimeDisplay value={window.startAt} /> – <TimeDisplay value={window.endAt} />
              <p>
                <Trans
                  i18nKey="devices.alertsAnalyticsMl"
                  values={{
                    value0: window.suppressAlerts ? t("devices.suppressed") : t("devices.enabled2"),
                    value1: window.excludeFromAnalytics
                      ? t("devices.excluded")
                      : t("devices.included"),
                    value2: window.excludeFromMl ? t("devices.excluded") : t("devices.included"),
                  }}
                />
              </p>
            </div>
            <div className="action-row">
              {window.status === MaintenanceWindowStatus.ACTIVE ? (
                <button
                  className="ghost-button"
                  disabled={workspace.isMaintenanceBusy}
                  onClick={() => void workspace.finishWindowNow(window.id)}
                >
                  {t("devices.finishNow")}
                </button>
              ) : null}
              {isOneOf(window.status, [MaintenanceStatus.ACTIVE, MaintenanceStatus.SCHEDULED]) ? (
                <button
                  className="ghost-button"
                  disabled={workspace.isMaintenanceBusy}
                  onClick={() => void workspace.cancelWindow(window.id)}
                >
                  {t("devices.cancelWindow")}
                </button>
              ) : null}
            </div>
          </article>
        ))}
      </section>
    </section>
  );
}
