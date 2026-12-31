import { ALL_FILTER, UNRESOLVED_FILTER } from "../../shared/filterValues";
import {
  AlertAction,
  AlertResponseStatus,
  acknowledgeAlert,
  AlertResponse,
  listAlerts,
  resolveAlert,
} from "../../alerts/alertsApi";
import { severityRank } from "../../alerts/alertSeverity";
import { useTranslation } from "react-i18next";
import { useState } from "react";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { useSectionResource } from "../../components/useSectionResource";

export function useDeviceAlertsWorkspace(deviceId: string | undefined) {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const resource = useSectionResource<AlertResponse[]>(deviceId);
  const deviceAlerts = resource.data ?? [];
  const setDeviceAlerts = resource.setData;
  const [deviceAlertStatusFilter, setDeviceAlertStatusFilter] = useState(ALL_FILTER);
  const [showAllDeviceAlerts, setShowAllDeviceAlerts] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const filteredDeviceAlerts = deviceAlerts
    .filter((alert) => {
      if (deviceAlertStatusFilter === UNRESOLVED_FILTER)
        return alert.status !== AlertResponseStatus.RESOLVED;
      return deviceAlertStatusFilter === ALL_FILTER || alert.status === deviceAlertStatusFilter;
    })
    .sort(
      (left, right) =>
        severityRank(right.severity) - severityRank(left.severity) ||
        new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime(),
    );
  const visibleDeviceAlerts = showAllDeviceAlerts
    ? filteredDeviceAlerts
    : filteredDeviceAlerts.slice(0, 12);

  async function loadDeviceAlerts(currentDeviceId = deviceId) {
    if (!currentDeviceId) {
      return;
    }
    await resource.load(
      () => listAlerts({ deviceId: currentDeviceId, limit: 100 }),
      (data) => !data.length,
    );
  }

  async function updateDeviceAlert(alertId: string, action: AlertAction) {
    setError(null);
    try {
      if (action === AlertAction.ACKNOWLEDGE) {
        await acknowledgeAlert(alertId);
      } else {
        const reason = await confirmation.confirm({
          title: t("devices.resolveAlert"),
          object: deviceAlerts.find((alert) => alert.id === alertId)?.title ?? alertId,
          impact: t("devices.theIncidentWillBeMarkedResolvedItsHistoryWill"),
          reasonRequired: true,
        });
        if (reason === null) {
          return;
        }
        await resolveAlert(alertId, reason);
      }
      await loadDeviceAlerts(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("devices.failedToUpdateAlert"),
      );
    }
  }

  return {
    resource,
    confirmationDialog: confirmation.dialog,
    deviceAlerts,
    setDeviceAlerts,
    deviceAlertStatusFilter,
    setDeviceAlertStatusFilter,
    showAllDeviceAlerts,
    setShowAllDeviceAlerts,
    filteredDeviceAlerts,
    visibleDeviceAlerts,
    error,
    setError,
    loadDeviceAlerts,
    updateDeviceAlert,
  };
}
