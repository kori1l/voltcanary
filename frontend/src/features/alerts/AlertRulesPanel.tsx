import { codeLabel } from "../../shared/codeLabel";
import { useState } from "react";
import { Trans, useTranslation } from "react-i18next";
import { Link, useSearchParams } from "react-router-dom";
import type { AlertRule } from "../../alerts/alertRulesApi";
import { PageNavigation } from "../../components/PageNavigation";
import { formatRuleScope } from "./AlertInbox";
import { AlertRuleEditor } from "./AlertRuleEditor";
import type { useAlertConsoleData } from "./useAlertConsoleData";

/** Rule editor and the current page of alert rules. The address can prefill a new rule. */
export function AlertRulesPanel({
  data,
  isPending,
  onToggle,
  onRemove,
}: {
  data: ReturnType<typeof useAlertConsoleData>;
  isPending: (command: string) => boolean;
  onToggle: (rule: AlertRule, enabled: boolean) => Promise<void>;
  onRemove: (rule: AlertRule) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [searchParams] = useSearchParams();
  const [ruleMessage, setRuleMessage] = useState<string | null>(null);
  const [editingRule, setEditingRule] = useState<AlertRule | null>(null);
  const rules = data.rules.data ?? [];
  const devices = data.devices.data ?? [];
  const locations = data.locations.data ?? [];
  const channels = data.channels.data ?? [];
  return (
    <section className="panel">
      <div className="section-header">
        <div>
          <h2>{t("pages.alertRules2")}</h2>
          <p>
            <Trans i18nKey="pages.onThisPage2" values={{ value0: rules.length }} />
          </p>
        </div>
      </div>
      <PageNavigation
        offset={data.rulePaging.page * data.rulePaging.size}
        size={data.rulePaging.size}
        hasMore={data.rulePaging.hasMore}
        loading={data.rules.refreshing}
        loaded={rules.length}
        onChange={(offset) => data.rulePaging.selectPage(offset / data.rulePaging.size)}
      />
      <AlertRuleEditor
        key={editingRule?.id ?? `${searchParams.get("metric")}:${searchParams.get("deviceId")}`}
        existing={editingRule ?? undefined}
        devices={devices}
        locations={locations}
        channels={channels}
        metric={searchParams.get("metric") ?? undefined}
        deviceId={searchParams.get("deviceId")}
        from={searchParams.get("from")}
        to={searchParams.get("to")}
        onCancel={editingRule ? () => setEditingRule(null) : undefined}
        onSaved={(rule) => {
          data.rules.update((current) => [rule, ...current.filter((item) => item.id !== rule.id)]);
          setEditingRule(null);
          setRuleMessage(t("pages.ruleSaved"));
        }}
      />
      {ruleMessage ? (
        <div className="status-note" role="status">
          {ruleMessage}
        </div>
      ) : null}{" "}
      <div className="notification-channel-list">
        {rules.map((rule) => (
          <article className="notification-channel-row" key={rule.id}>
            <div>
              <strong>{rule.name}</strong>
              <span>
                {codeLabel(rule.ruleType)} - {codeLabel(rule.metric)} - {formatRuleScope(rule)} -{" "}
                {codeLabel(rule.severity)} -{" "}
                {rule.enabled ? t("devices.enabled") : t("features.disabled")}
              </span>
            </div>
            <div className="action-row">
              <button type="button" className="ghost-button" onClick={() => setEditingRule(rule)}>
                {t("pages.editRule")}
              </button>
              <button
                className="ghost-button"
                type="button"
                disabled={isPending(`rule:${rule.id}:toggle`)}
                onClick={() => void onToggle(rule, !rule.enabled)}
              >
                {rule.enabled ? t("devices.disable") : t("devices.enable")}
              </button>
              <Link
                className="ghost-button button-link"
                to={`/alerts?ruleId=${encodeURIComponent(rule.id)}`}
              >
                {t("devices.viewAlerts")}
              </Link>
              <button
                className="ghost-button"
                type="button"
                disabled={isPending(`rule:${rule.id}:delete`)}
                onClick={() => void onRemove(rule)}
              >
                {t("devices.delete")}
              </button>
            </div>
          </article>
        ))}
      </div>
    </section>
  );
}
