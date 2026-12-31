import { AlertRulesPanel } from "../features/alerts/AlertRulesPanel";
import { ALL_FILTER, UNRESOLVED_FILTER } from "../shared/filterValues";
import { AlertsView, AlertInboxControls } from "../features/alerts/AlertInboxControls";
import {
  AlertAction,
  AlertResponseStatus,
  acknowledgeAlert,
  getAlertSummary,
  resolveAlert,
} from "../alerts/alertsApi";
import { AlertSeverity } from "../alerts/alertRuleContract";
import { severityRank } from "../alerts/alertSeverity";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { useTranslation } from "react-i18next";
import { AlertInbox, fixKnownTypos } from "../features/alerts/AlertInbox";
import { useMemo, useState, useEffectEvent } from "react";
import {
  AlertRule,
  deleteAlertRule,
  disableAlertRule,
  enableAlertRule,
} from "../alerts/alertRulesApi";
import {
  listNotificationAttempts,
  listNotificationChannels,
  NotificationAttemptResponse,
} from "../alerts/notificationsApi";
import { listDevices, listLocations } from "../devices/devicesApi";
import { useAlertConsoleData } from "../features/alerts/useAlertConsoleData";
import { SectionFeedback } from "../components/SectionFeedback";
import { useActionConfirmation } from "../components/useActionConfirmation";
import { useEntityResources } from "../components/useEntityResources";
import { useConsoleQuery } from "../app/useConsoleQuery";
import { CommandFeedback } from "../components/CommandFeedback";
import { useEntityCommands } from "../components/useEntityCommands";
import { PageNavigation } from "../components/PageNavigation";
import { useTaskEvidence } from "../aiAgent/taskEvidence";

const ALERT_LIMIT = 100;

export function AlertsPage() {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const commands = useEntityCommands();
  const query = useConsoleQuery();
  const attempts = useEntityResources<NotificationAttemptResponse[]>("alert-history");
  const [expandedAttempts, setExpandedAttempts] = useState<Record<string, boolean>>({});
  const [activeView, setActiveView] = query.state<AlertsView>("view", AlertsView.INBOX);
  const [deviceFilter] = query.state<string>("deviceId", ALL_FILTER);
  const [severityFilter] = query.state<string>("severity", ALL_FILTER);
  const [statusFilter] = query.state<string>("status", ALL_FILTER);
  const [ruleFilter] = query.state<string>("ruleId", ALL_FILTER);
  const [sortOrder, setSortOrder] = query.state<string>("sort", "severity");

  const serverStatusFilter =
    statusFilter === UNRESOLVED_FILTER || statusFilter === ALL_FILTER ? undefined : statusFilter;
  const requestFilters = {
    deviceId: deviceFilter === ALL_FILTER ? undefined : deviceFilter,
    severity: severityFilter === ALL_FILTER ? undefined : severityFilter,
    status: serverStatusFilter,
    ruleId: ruleFilter === ALL_FILTER ? undefined : ruleFilter,
    limit: ALERT_LIMIT,
  };

  const [offsetValue] = query.state<string>("offset", "0");
  const offset = Math.floor(Number(offsetValue) / 100) * 100;
  const data = useAlertConsoleData(requestFilters, offset / 100);
  const alerts = data.alerts.data ?? [];
  const summary = data.summary.data;
  const rules = data.rules.data ?? [];
  const devices = data.devices.data ?? [];
  const locations = data.locations.data ?? [];
  const selectedIncident = alerts.find((alert) => alert.id === query.params.get("alertId"));
  useTaskEvidence({
    names: {
      incident: selectedIncident?.title || selectedIncident?.alertType,
      device: devices.find((device) => device.id === deviceFilter)?.name,
    },
  });
  const isLoading = data.alerts.refreshing || data.summary.refreshing;
  const load = data.load;
  const setRules = data.rules.update;

  const loadIncidents = useEffectEvent(() => load(false));
  useTriggeredEffect(
    [deviceFilter, severityFilter, statusFilter, ruleFilter, offset],
    [],
    () => void loadIncidents(),
  );

  function updateRuleFilter(nextRuleId: string) {
    query.update({ ruleId: nextRuleId === ALL_FILTER ? null : nextRuleId, offset: null });
    setActiveView(AlertsView.INBOX);
  }

  async function updateStatus(alertId: string, action: AlertAction) {
    let reason = "";
    const alert = alerts.find((item) => item.id === alertId);
    await commands.run(`alert:${alertId}:${action}`, {
      label: t(
        action === AlertAction.ACKNOWLEDGE ? "pages.acknowledgeValue" : "pages.resolveValue",
        {
          value0: alert?.title ?? t("pages.alert"),
        },
      ),
      review:
        action === AlertAction.RESOLVE
          ? async () => {
              const answer = await confirmation.confirm({
                title: t("devices.resolveAlert"),
                object: alert?.title ?? alertId,
                impact: t("pages.thisMarksTheIncidentResolvedAndRecordsYourReason"),
                reasonRequired: true,
              });
              reason = answer ?? "";
              return answer !== null;
            }
          : undefined,
      mutate: () =>
        action === AlertAction.ACKNOWLEDGE
          ? acknowledgeAlert(alertId)
          : resolveAlert(alertId, reason),
      onCommitted: (updated) =>
        data.alerts.update((current) =>
          current.map((item) =>
            item.id === (updated.alertId ?? updated.id ?? alertId)
              ? {
                  ...item,
                  status:
                    action === AlertAction.ACKNOWLEDGE
                      ? AlertResponseStatus.ACKNOWLEDGED
                      : AlertResponseStatus.RESOLVED,
                  resolutionReason: action === AlertAction.RESOLVE ? reason : item.resolutionReason,
                }
              : item,
          ),
        ),
      refresh: load,
    });
  }

  async function toggleAttempts(alertId: string) {
    const nextExpanded = !expandedAttempts[alertId];
    setExpandedAttempts((current) => ({ ...current, [alertId]: nextExpanded }));
    if (nextExpanded) query.update({ alertId });
    if (!nextExpanded || attempts.items[alertId]?.data) {
      return;
    }
    await retryAttempts(alertId);
  }

  async function retryAttempts(alertId: string) {
    await attempts.load(
      alertId,
      () => listNotificationAttempts(alertId),
      (items) => !items.length,
    );
  }

  async function setRuleEnabled(rule: AlertRule, enabled: boolean) {
    await commands.run(`rule:${rule.id}:toggle`, {
      label: t(enabled ? "features.enableValue" : "features.disableValue", { value0: rule.name }),
      mutate: () => (enabled ? enableAlertRule(rule.id) : disableAlertRule(rule.id)),
      onCommitted: (updated) =>
        setRules((current) => current.map((item) => (item.id === updated.id ? updated : item))),
      refresh: load,
    });
  }

  async function removeRule(rule: AlertRule) {
    await commands.run(`rule:${rule.id}:delete`, {
      label: t("pages.deleteValue", { value0: rule.name }),
      review: async () =>
        (await confirmation.confirm({
          title: t("pages.deleteRule"),
          object: rule.name,
          impact: t("pages.removesThisRuleFromFutureEvaluationExistingAlertHistory"),
        })) !== null,
      mutate: () => deleteAlertRule(rule.id),
      onCommitted: () => {
        setRules((current) => current.filter((item) => item.id !== rule.id));
        if (ruleFilter === rule.id) updateRuleFilter(ALL_FILTER);
      },
      refresh: load,
    });
  }

  const deviceById = useMemo(
    () => new Map(devices.map((device) => [device.id, device])),
    [devices],
  );
  const locationById = useMemo(
    () => new Map(locations.map((location) => [location.id, fixKnownTypos(location.name)])),
    [locations],
  );
  const ruleById = useMemo(() => new Map(rules.map((rule) => [rule.id, rule])), [rules]);
  const visibleAlerts = useMemo(() => {
    return alerts
      .filter((alert) =>
        statusFilter === UNRESOLVED_FILTER ? alert.status !== AlertResponseStatus.RESOLVED : true,
      )
      .sort(
        (left, right) =>
          (sortOrder === "severity"
            ? severityRank(right.severity) - severityRank(left.severity)
            : sortOrder === "status"
              ? left.status.localeCompare(right.status)
              : 0) || new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime(),
      );
  }, [alerts, statusFilter, sortOrder]);
  const severities = [
    AlertSeverity.CRITICAL,
    AlertSeverity.HIGH,
    AlertSeverity.WARNING,
    AlertSeverity.INFO,
  ];

  return (
    <>
      {confirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      <header className="page-header page-header-row">
        <div>
          <h1>{t("app.alerts2")}</h1>
          <p>{t("pages.reviewActiveIssuesDeliveryStatusAndSourceContextFromAnalytics")}</p>
        </div>
        <button
          className="ghost-button"
          type="button"
          onClick={() => void load()}
          disabled={isLoading}
        >
          {t("features.refresh")}
        </button>
      </header>

      <AlertInboxControls
        view={activeView}
        onView={setActiveView}
        device={deviceFilter}
        devices={devices}
        onDevice={(id) => query.update({ deviceId: id || null, offset: null })}
        severity={severityFilter}
        severities={severities}
        onSeverity={(value) =>
          query.update({ severity: value === ALL_FILTER ? null : value, offset: null })
        }
        status={statusFilter}
        onStatus={(value) =>
          query.update({ status: value === ALL_FILTER ? null : value, offset: null })
        }
        rule={ruleFilter}
        rules={rules}
        onRule={updateRuleFilter}
        sort={sortOrder}
        onSort={setSortOrder}
        scope={JSON.stringify([requestFilters, offset])}
        refresh={load}
        onClear={() =>
          query.update({ deviceId: null, severity: null, status: null, ruleId: null, offset: null })
        }
      />

      <section className="alert-summary-panel compact-alert-summary">
        <div className="alert-summary-counts">
          <SummaryMetric
            label={t("devices.open")}
            value={summary ? (summary.byStatus.OPEN ?? 0) : undefined}
          />
          <SummaryMetric
            label={t("devices.acknowledged")}
            value={summary ? (summary.byStatus.ACKNOWLEDGED ?? 0) : undefined}
          />
          <SummaryMetric
            label={t("devices.resolved")}
            value={summary ? (summary.byStatus.RESOLVED ?? 0) : undefined}
          />
          <SummaryMetric
            label={t("features.critical")}
            value={summary ? (summary.bySeverity.CRITICAL ?? 0) : undefined}
          />
        </div>
      </section>

      <SectionFeedback
        resource={data.summary}
        label={t("pages.alertSummary")}
        onRetry={() => void data.summary.load(() => getAlertSummary(requestFilters))}
      />
      <SectionFeedback
        resource={data.alerts}
        label={t("pages.alertInbox")}
        onRetry={() => void load(false)}
      />
      <SectionFeedback
        resource={data.devices}
        label={t("pages.deviceNames")}
        onRetry={() => void data.devices.load(listDevices)}
      />
      <SectionFeedback
        resource={data.locations}
        label={t("pages.locationNames")}
        onRetry={() => void data.locations.load(listLocations)}
      />
      <SectionFeedback
        resource={data.rules}
        label={t("pages.alertRules")}
        onRetry={() => void data.reloadRules()}
      />
      <SectionFeedback
        resource={data.channels}
        label={t("pages.notificationChannels")}
        onRetry={() => void data.channels.load(listNotificationChannels)}
      />

      {activeView === AlertsView.RULES ? (
        <AlertRulesPanel
          data={data}
          isPending={commands.isPending}
          onToggle={setRuleEnabled}
          onRemove={removeRule}
        />
      ) : null}

      {activeView === AlertsView.INBOX && isLoading ? (
        <section className="panel">{t("pages.loadingAlerts")}</section>
      ) : null}

      {activeView === AlertsView.INBOX && (data.pagination?.hasNext || offset > 0) ? (
        <PageNavigation
          offset={offset}
          size={100}
          hasMore={data.pagination?.hasNext ?? false}
          loading={isLoading}
          loaded={visibleAlerts.length}
          total={statusFilter === UNRESOLVED_FILTER ? undefined : data.pagination?.totalElements}
          onChange={(next) => query.update({ offset: next || null })}
        />
      ) : null}
      {activeView === AlertsView.INBOX && data.alerts.data !== null ? (
        <AlertInbox
          alerts={visibleAlerts}
          deviceById={deviceById}
          locationById={locationById}
          ruleById={ruleById}
          attemptsByAlert={attempts.items}
          expandedAttempts={expandedAttempts}
          onRetryAttempts={retryAttempts}
          onAttempts={toggleAttempts}
          onUpdate={updateStatus}
          isPending={(id, action) => commands.isPending(`alert:${id}:${action}`)}
        />
      ) : null}
    </>
  );
}

function SummaryMetric({ label, value }: { label: string; value: number | undefined }) {
  const { t } = useTranslation();
  return (
    <article>
      <strong title={value === undefined ? t("pages.countUnavailable") : t("pages.recordedCount")}>
        {value ?? "—"}
      </strong>
      <span>{label}</span>
    </article>
  );
}
