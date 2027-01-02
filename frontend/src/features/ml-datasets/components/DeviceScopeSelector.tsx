import { codeLabel } from "../../../shared/codeLabel";
import { ALL_FILTER } from "../../../shared/filterValues";
import { DeviceStatus, type Device } from "../../../devices/devicesApi";
import { Trans, useTranslation } from "react-i18next";
import type { DatasetWorkbenchDraft } from "../model/datasetWorkbench.types";
import { filterDevices, selectedDeviceSummary } from "../model/datasetWorkbench.utils";
import { statusLabel } from "../model/datasetWorkbenchFormat";
import type { MlDatasetWorkbenchPreviewResponse } from "../../../analytics/mlDatasetPreviewContract";
import { DeviceChoiceAdder } from "../../../devices/DeviceChoiceAdder";

export function DeviceScopeSelector({
  devices,
  draft,
  preview,
  onPatch,
  onDeviceAdded,
}: {
  devices: Device[];
  draft: DatasetWorkbenchDraft;
  preview: MlDatasetWorkbenchPreviewResponse | null;
  onPatch: (patch: Partial<DatasetWorkbenchDraft>, affectsPreview?: boolean) => void;
  onDeviceAdded?: (device: Device) => void;
}) {
  const { t } = useTranslation();
  const filteredDevices = filterDevices(devices, draft);
  const summary = selectedDeviceSummary(devices, draft.deviceIds, preview);
  const deviceTypes = Array.from(new Set(devices.map((device) => device.type))).sort();
  const statuses = ["ACTIVE", "DISABLED", DeviceStatus.OFFLINE, DeviceStatus.DECOMMISSIONED];

  return (
    <section className="workbench-section" aria-labelledby="workbench-device-scope-title">
      {onDeviceAdded ? <DeviceChoiceAdder onAdd={onDeviceAdded} /> : null}
      <div className="workbench-section-header">
        <div>
          <h3 id="workbench-device-scope-title">{t("features.deviceScope")}</h3>
          <span>
            <Trans
              i18nKey="features.selectedActiveTelemetryPresent"
              values={{
                value0: summary.selectedCount,
                value1: summary.activeCount,
                value2: summary.telemetryPresentCount,
              }}
            />
          </span>
        </div>
      </div>
      <div className="workbench-control-grid">
        <label>
          {t("features.search")}{" "}
          <input
            aria-label={t("features.deviceSearch")}
            placeholder={t("features.nameIdTypeStatusLocation")}
            value={draft.deviceQuery}
            onChange={(event) => onPatch({ deviceQuery: event.target.value }, false)}
          />
        </label>
        <label>
          {t("devices.type")}{" "}
          <select
            value={draft.deviceTypeFilter}
            onChange={(event) => onPatch({ deviceTypeFilter: event.target.value })}
          >
            <option value={ALL_FILTER}>{t("features.allTypes")}</option>
            {deviceTypes.map((type) => (
              <option key={type} value={type}>
                {codeLabel(type)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("devices.status")}{" "}
          <select
            value={draft.deviceStatusFilter}
            onChange={(event) => onPatch({ deviceStatusFilter: event.target.value }, false)}
          >
            <option value={ALL_FILTER}>{t("devices.allStatuses")}</option>
            {statuses.map((status) => (
              <option key={status} value={status}>
                {statusLabel(status)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {devices.length === 0 ? (
        <div className="empty-state">
          {t("features.deviceListUnavailableRetryAfterTheDeviceServiceIsReachable")}
        </div>
      ) : (
        <div
          className="workbench-device-checklist"
          role="group"
          aria-label={t("features.deviceSelector")}
        >
          {filteredDevices.length === 0 ? (
            <div className="empty-state">
              {t("features.noDevicesMatchTheCurrentSearchAndFilters")}
            </div>
          ) : (
            filteredDevices.map((device) => {
              const selected = draft.deviceIds.includes(device.id);
              const telemetryState = deviceHasTelemetryMetadata(device, preview)
                ? t("features.telemetryPresent2")
                : t("features.telemetryUnknown");
              return (
                <label
                  className={`workbench-device-row ${selected ? "workbench-device-row-selected" : ""}`}
                  key={device.id}
                >
                  <input
                    checked={selected}
                    onChange={(event) => {
                      const nextIds = event.target.checked
                        ? [...draft.deviceIds, device.id]
                        : draft.deviceIds.filter((id) => id !== device.id);
                      onPatch({ deviceIds: nextIds });
                    }}
                    type="checkbox"
                  />
                  <span className="workbench-device-main">
                    <strong>{device.name}</strong>
                    <small>
                      {codeLabel(device.type)} / {statusLabel(device.status)}
                      {device.locationId ? ` / ${device.locationId}` : ""}
                    </small>
                  </span>
                  <span className="workbench-device-context">
                    <small>{telemetryState}</small>
                    <code>{shortId(device.id)}</code>
                  </span>
                </label>
              );
            })
          )}
        </div>
      )}
      <dl className="workbench-summary-grid">
        <div>
          <dt>{t("features.knownSelected")}</dt>
          <dd>{summary.knownCount}</dd>
        </div>
        <div>
          <dt>{t("features.inactive")}</dt>
          <dd>{summary.inactiveCount}</dd>
        </div>
        <div>
          <dt>{t("features.missingTelemetry")}</dt>
          <dd>{summary.missingTelemetryCount}</dd>
        </div>
        <div>
          <dt>{t("aiAgent.unavailable")}</dt>
          <dd>{summary.staleDeviceIds.length}</dd>
        </div>
      </dl>
      {summary.staleDeviceIds.length > 0 && (
        <div className="warning-message">
          {t("features.unavailableDevicesInDraft")} {summary.staleDeviceIds.join(", ")}
        </div>
      )}
    </section>
  );
}

function deviceHasTelemetryMetadata(
  device: Device,
  preview: MlDatasetWorkbenchPreviewResponse | null,
) {
  if (preview?.availableMetrics.some((metric) => metric.devicesWithMetric > 0)) {
    return true;
  }
  const metadata = device.metadata ?? {};
  return ["metrics", "mlMetrics", "telemetryMetrics"].some((key) => {
    const raw = metadata[key];
    if (Array.isArray(raw)) {
      return raw.length > 0;
    }
    if (typeof raw === "string") {
      return raw.split(/[\n,]+/).some((item) => item.trim());
    }
    return false;
  });
}

function shortId(id: string) {
  return id.length <= 12 ? id : `${id.slice(0, 8)}...${id.slice(-4)}`;
}
