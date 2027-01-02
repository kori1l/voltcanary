import { codeLabel } from "../../shared/codeLabel";
import { AlertResponseStatus } from "../../alerts/alertsApi";
import { ALL_FILTER, UNRESOLVED_FILTER } from "../../shared/filterValues";
import { useTranslation } from "react-i18next";
import { CompactEntityFilter } from "../../components/CompactEntityFilter";
import { ReadRefresh } from "../../components/ReadRefresh";
import { loadDeviceOptions } from "../../devices/fleetEntityOptions";
import type { Device } from "../../devices/devicesApi";
import type { AlertRule } from "../../alerts/alertRulesApi";

interface Props {
  view: string;
  onView: (value: AlertsView) => void;
  device: string;
  devices: Device[];
  onDevice: (id: string) => void;
  severity: string;
  severities: string[];
  onSeverity: (value: string) => void;
  status: string;
  onStatus: (value: string) => void;
  rule: string;
  rules: AlertRule[];
  onRule: (value: string) => void;
  sort: string;
  onSort: (value: string) => void;
  onClear: () => void;
  scope: string;
  refresh: () => Promise<unknown>;
}
export const AlertsView = {
  INBOX: "inbox",
  RULES: "rules",
} as const;
export type AlertsView = (typeof AlertsView)[keyof typeof AlertsView];

export function AlertInboxControls(p: Props) {
  const { t } = useTranslation();
  return (
    <section className="panel compact-console-controls">
      <div className="device-inventory-controls">
        <div className="action-row">
          <button
            type="button"
            className={p.view === AlertsView.INBOX ? "primary-button" : "ghost-button"}
            onClick={() => p.onView(AlertsView.INBOX)}
          >
            {t("features.inbox")}
          </button>
          <button
            type="button"
            className={p.view === AlertsView.RULES ? "primary-button" : "ghost-button"}
            onClick={() => p.onView(AlertsView.RULES)}
          >
            {t("features.rules")}
          </button>
        </div>
        {p.view === AlertsView.INBOX ? (
          <>
            <CompactEntityFilter
              label={t("devices.device")}
              allLabel={t("features.allDevices")}
              value={p.device === ALL_FILTER ? "" : p.device}
              options={p.devices.map((d) => ({ id: d.id, name: d.name }))}
              loadOptions={loadDeviceOptions}
              onChange={p.onDevice}
            />
            <label>
              <span className="sr-only">{t("devices.severity")}</span>
              <select value={p.severity} onChange={(e) => p.onSeverity(e.target.value)}>
                <option value={ALL_FILTER}>{t("features.allSeverities")}</option>
                {p.severities.map((s) => (
                  <option key={s} value={s}>
                    {codeLabel(s)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <span className="sr-only">{t("devices.status")}</span>
              <select value={p.status} onChange={(e) => p.onStatus(e.target.value)}>
                <option value={UNRESOLVED_FILTER}>{t("devices.activeOnly")}</option>
                <option value={ALL_FILTER}>{t("devices.allStatuses")}</option>
                <option value={AlertResponseStatus.OPEN}>{t("devices.open")}</option>
                <option value={AlertResponseStatus.ACKNOWLEDGED}>
                  {t("devices.acknowledged")}
                </option>
                <option value={AlertResponseStatus.RESOLVED}>{t("devices.resolved")}</option>
              </select>
            </label>
            <label>
              <span className="sr-only">{t("features.rule")}</span>
              <select value={p.rule} onChange={(e) => p.onRule(e.target.value)}>
                <option value={ALL_FILTER}>{t("features.allRules")}</option>
                {p.rules.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.name}
                  </option>
                ))}
              </select>
            </label>
            {p.rule !== ALL_FILTER ? (
              <button type="button" className="ghost-button" onClick={() => p.onRule(ALL_FILTER)}>
                {t("features.clearRule")}
              </button>
            ) : null}
            <button type="button" className="ghost-button" onClick={p.onClear}>
              {t("devices.clearFilters")}
            </button>
          </>
        ) : null}
        <details className="device-inventory-more">
          <summary>{t("devices.options")}</summary>
          <div className="device-inventory-popover">
            {p.view === AlertsView.INBOX ? (
              <label>
                {t("features.sortAlerts")}{" "}
                <select value={p.sort} onChange={(e) => p.onSort(e.target.value)}>
                  <option value="severity">{t("features.severityThenNewest")}</option>
                  <option value="time">{t("features.newestFirst")}</option>
                  <option value="status">{t("features.statusThenNewest")}</option>
                </select>
              </label>
            ) : null}
            <ReadRefresh scope={p.scope} refresh={p.refresh} />
          </div>
        </details>
      </div>
    </section>
  );
}
