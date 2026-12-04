import {
  AlertRuleType,
  AlertRuleScopeType,
  AlertRuleConditionType,
  AlertSeverity,
  alertRuleTypeSchema,
  alertRuleScopeSchema,
  alertRuleConditionSchema,
  alertSeveritySchema,
  alertRuleDraftSchema,
  alertRuleEditorPolicy,
} from "../../alerts/alertRuleContract";
import { Trans, useTranslation } from "react-i18next";
import { FormEvent, useState } from "react";
import {
  AlertRule,
  AlertRuleRequest,
  AlertRuleTestResponse,
  createAlertRule,
  NotificationChannelResponse,
  testAlertRule,
  updateAlertRule,
  listAlertRules,
  alertRulePageSize,
} from "../../alerts/alertsApi";
import { Device, Location } from "../../devices/devicesApi";
import { EntitySelector } from "../../components/EntitySelector";
import { DEFAULT_METRIC_DEFINITIONS } from "../telemetry/model/telemetry.constants";
import { getMetricDefinition } from "../telemetry/model/telemetry.utils";
import { TimezoneNote } from "../../components/TimeDisplay";
import { draftScope, sessionUserId } from "../../components/scopedDrafts";
import { useScopedDraftValue } from "../../components/useScopedDraftValue";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../components/workflowDraftContext";
import { CommandFeedback } from "../../components/CommandFeedback";
import { useEntityCommands } from "../../components/useEntityCommands";
import { PageNavigation } from "../../components/PageNavigation";

const conditions = Object.values(AlertRuleConditionType);
const ruleTypes = Object.values(AlertRuleType);
const thresholdConditions = new Set<AlertRuleConditionType>([
  AlertRuleConditionType.ABOVE_THRESHOLD,
  AlertRuleConditionType.BELOW_THRESHOLD,
]);
const pointCountConditions = new Set<AlertRuleConditionType>([
  AlertRuleConditionType.GROWTH_RATE,
  AlertRuleConditionType.LONG_HIGH_RUN,
]);
const resourceScopes = new Set<AlertRuleScopeType>([
  AlertRuleScopeType.LOCATION,
  AlertRuleScopeType.DEVICE,
]);
export function AlertRuleEditor({
  existing,
  devices,
  locations,
  channels,
  metric = "activePowerW",
  deviceId,
  from,
  to,
  onSaved,
  onCancel,
}: {
  existing?: AlertRule;
  devices: Device[];
  locations: Location[];
  channels: NotificationChannelResponse[];
  metric?: string;
  deviceId?: string | null;
  from?: string | null;
  to?: string | null;
  onSaved: (rule: AlertRule) => void;
  onCancel?: () => void;
}) {
  const { t } = useTranslation();
  const commands = useEntityCommands();
  const [matchingRecords, setMatchingRecords] = useState<AlertRule[]>([]);
  const [matchingPaging, setMatchingPaging] = useState({ page: 0, loaded: 0, loading: false });
  const commandKey = existing ? `rule:${existing.id}:update` : "rule:create";
  const initial: AlertRuleRequest = existing
    ? {
        name: existing.name,
        description: existing.description,
        ruleType: existing.ruleType,
        enabled: existing.enabled,
        scopeType: existing.scopeType,
        scopeId: existing.scopeId,
        deviceType: existing.deviceType,
        metric: existing.metric,
        conditionType: existing.conditionType,
        threshold: existing.threshold,
        thresholdUnit: existing.thresholdUnit,
        baselineMultiplier: existing.baselineMultiplier,
        minPoints: existing.minPoints,
        severity: existing.severity,
        cooldownSeconds: existing.cooldownSeconds,
        deduplicationWindowSeconds: existing.deduplicationWindowSeconds,
        notificationChannelIds: existing.notificationChannelIds,
        config: existing.config,
      }
    : {
        name: t("features.powerSpikeRule"),
        ruleType: AlertRuleType.POWER_SPIKE,
        enabled: true,
        scopeType: deviceId ? AlertRuleScopeType.DEVICE : AlertRuleScopeType.FLEET,
        scopeId: deviceId || null,
        metric,
        conditionType: AlertRuleConditionType.BASELINE_MULTIPLIER,
        threshold: null,
        baselineMultiplier: alertRuleEditorPolicy.baselineMultiplier,
        severity: AlertSeverity.WARNING,
        cooldownSeconds: alertRuleEditorPolicy.cooldownSeconds,
        deduplicationWindowSeconds: alertRuleEditorPolicy.deduplicationWindowSeconds,
        notificationChannelIds: [],
        config: {},
      };
  const scope = draftScope(
    existing?.accountId ?? sessionUserId(),
    existing?.id ?? "new-alert-rule",
    String(existing?.version ?? "new-v1"),
  );
  const { config: initialConfig, ...persistedInitial } = initial;
  const allowedFields = [
    ...Object.keys(persistedInitial),
    "description",
    "deviceType",
    "thresholdUnit",
    "minPoints",
  ];
  const [draft, setDraft, clearDraft, recovered] = useScopedDraftValue(
    scope,
    initial,
    (value) => {
      const decoded = alertRuleDraftSchema.safeParse(value);
      return decoded.success ? decoded.data : null;
    },
    undefined,
    allowedFields,
  );
  useWorkflowDraft(recovered, clearDraft);
  const local = (value: string | null | undefined, fallback: number) => {
    const date = value && Number.isFinite(Date.parse(value)) ? new Date(value) : new Date(fallback);
    return new Date(
      date.getTime() - date.getTimezoneOffset() * alertRuleEditorPolicy.millisecondsPerMinute,
    )
      .toISOString()
      .slice(0, alertRuleEditorPolicy.localDateTimeLength);
  };
  const [testFrom, setTestFrom] = useState(
    local(from, Date.now() - alertRuleEditorPolicy.defaultPreviewRangeMs),
  );
  const [testTo, setTestTo] = useState(local(to, Date.now()));
  const [result, setResult] = useState<AlertRuleTestResponse | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const update = (values: Partial<AlertRuleRequest>) => {
    setDraft((current) => ({ ...current, ...values }));
    setResult(null);
  };
  const thresholdRequired = thresholdConditions.has(draft.conditionType);
  const multiplierRequired = draft.conditionType === AlertRuleConditionType.BASELINE_MULTIPLIER;
  const pointsRequired = pointCountConditions.has(draft.conditionType);
  const valid = Boolean(
    draft.name.trim() &&
    draft.metric &&
    (!thresholdRequired ||
      (draft.threshold !== null &&
        draft.threshold !== undefined &&
        Number.isFinite(draft.threshold))) &&
    (!multiplierRequired || (draft.baselineMultiplier && draft.baselineMultiplier > 0)) &&
    (!pointsRequired || (draft.minPoints && draft.minPoints >= 1)) &&
    (!resourceScopes.has(draft.scopeType) || draft.scopeId) &&
    (draft.scopeType !== AlertRuleScopeType.DEVICE_TYPE || draft.deviceType),
  );
  const validInterval =
    Number.isFinite(Date.parse(testFrom)) &&
    Number.isFinite(Date.parse(testTo)) &&
    Date.parse(testFrom) < Date.parse(testTo);
  const payload = (): AlertRuleRequest => ({
    ...draft,
    name: draft.name.trim(),
    threshold: thresholdRequired ? draft.threshold : null,
    thresholdUnit: thresholdRequired
      ? getMetricDefinition(draft.metric).unit || draft.thresholdUnit
      : null,
    baselineMultiplier: multiplierRequired ? draft.baselineMultiplier : null,
    minPoints: pointsRequired ? draft.minPoints : null,
  });
  async function readMatching(page: number) {
    setMatchingRecords([]);
    setMatchingPaging({ page, loaded: 0, loading: true });
    try {
      const records = await listAlertRules(
        { metric: draft.metric, scopeType: draft.scopeType, ruleType: draft.ruleType },
        page,
      );
      if (!Array.isArray(records)) throw new Error(t("features.unavailableRules"));
      setMatchingRecords(
        records.filter((rule) => rule.name === draft.name && rule.scopeId === draft.scopeId),
      );
      setMatchingPaging({ page, loaded: records.length, loading: false });
      return true;
    } catch (failure) {
      setMatchingPaging({ page, loaded: 0, loading: false });
      setError(failure instanceof Error ? failure.message : t("features.ruleRecordsUnavailable"));
      throw failure;
    }
  }

  async function execute(test: boolean) {
    if (busy || !valid || (test && !validInterval)) return;
    setBusy(true);
    setError(null);
    try {
      if (test)
        setResult(
          await testAlertRule({
            deviceId:
              draft.scopeType === AlertRuleScopeType.DEVICE
                ? draft.scopeId || undefined
                : undefined,
            rule: payload(),
            from: new Date(testFrom).toISOString(),
            to: new Date(testTo).toISOString(),
          }),
        );
      else {
        await commands.run(commandKey, {
          label: existing ? t("features.saveRule") : t("features.createRule"),
          nonIdempotent: !existing,
          mutate: () =>
            existing ? updateAlertRule(existing.id, payload()) : createAlertRule(payload()),
          onCommitted: (saved) => {
            clearDraft();
            markWorkflowDraftSaved("alert-rule");
            onSaved(saved);
          },
          refresh: () => readMatching(0),
        });
      }
    } catch (error) {
      setError(error instanceof Error ? error.message : t("features.ruleRequestFailed"));
    } finally {
      setBusy(false);
    }
  }
  return (
    <form
      className="form-stack"
      data-draft-id="alert-rule"
      onSubmit={(event: FormEvent) => {
        event.preventDefault();
        void execute(false);
      }}
    >
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes[commandKey]?.phase === "unknown-result" ? (
        <div>
          <p>{t("features.reviewMatchingRulesBeforeCreatingAnotherNamesDoNotEstablish")}</p>
          {matchingRecords.map((rule) => (
            <button
              type="button"
              key={rule.id}
              onClick={() => {
                commands.reconcile(commandKey, rule);
                clearDraft();
                onSaved(rule);
              }}
            >
              <Trans
                i18nKey="features.useMatchingRule2"
                values={{ value0: rule.name, value1: rule.id }}
              />
            </button>
          ))}
          <PageNavigation
            offset={matchingPaging.page * alertRulePageSize}
            size={alertRulePageSize}
            loaded={matchingPaging.loaded}
            loading={matchingPaging.loading}
            hasMore={matchingPaging.loaded === alertRulePageSize}
            onChange={(offset) => {
              void readMatching(offset / alertRulePageSize).catch(() => {});
            }}
          />
        </div>
      ) : null}
      {recovered ? (
        <p role="status">{t("features.recoveredRuleDraftForThisAccountAndBaseVersionReview")}</p>
      ) : null}
      <h3>
        {existing ? t("features.editValue", { value0: existing.name }) : t("features.createRule")}
      </h3>
      <div className="form-grid-two">
        <label>
          {t("features.ruleName")}{" "}
          <input
            required
            value={draft.name}
            onChange={(event) => update({ name: event.target.value })}
          />
        </label>
        <label>
          {t("features.ruleType")}{" "}
          <select
            value={draft.ruleType}
            onChange={(event) =>
              update({ ruleType: alertRuleTypeSchema.parse(event.target.value) })
            }
          >
            {ruleTypes.map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleType.${value}`)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("devices.metric")}{" "}
          <select value={draft.metric} onChange={(event) => update({ metric: event.target.value })}>
            {!DEFAULT_METRIC_DEFINITIONS.some((metric) => metric.key === draft.metric) ? (
              <option value={draft.metric}>
                <Trans i18nKey="features.savedCustomMetric2" values={{ value0: draft.metric }} />
              </option>
            ) : null}
            {DEFAULT_METRIC_DEFINITIONS.map((metric) => (
              <option key={metric.key} value={metric.key}>
                {metric.name} {metric.unit ? `(${metric.unit})` : ""}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.condition")}{" "}
          <select
            value={draft.conditionType}
            onChange={(event) =>
              update({ conditionType: alertRuleConditionSchema.parse(event.target.value) })
            }
          >
            {conditions.map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleCondition.${value}`)}
              </option>
            ))}
          </select>
        </label>
        {thresholdRequired ? (
          <label>
            {t("features.threshold")}
            {getMetricDefinition(draft.metric).unit || t("alerts.metricUnits")})
            <input
              required
              type="number"
              step="any"
              value={draft.threshold ?? ""}
              onChange={(event) =>
                update({ threshold: event.target.value ? Number(event.target.value) : null })
              }
            />
          </label>
        ) : null}
        {multiplierRequired ? (
          <label>
            {t("features.baselineMultiplier")}{" "}
            <input
              required
              type="number"
              step="0.1"
              min="0.1"
              value={draft.baselineMultiplier ?? ""}
              onChange={(event) => update({ baselineMultiplier: Number(event.target.value) })}
            />
          </label>
        ) : null}
        {pointsRequired ? (
          <label>
            {t("features.minimumPoints")}{" "}
            <input
              required
              type="number"
              min="1"
              step="1"
              value={draft.minPoints ?? ""}
              onChange={(event) => update({ minPoints: Number(event.target.value) })}
            />
          </label>
        ) : null}
        {draft.conditionType === AlertRuleConditionType.MISSING_TELEMETRY ? (
          <p>{t("features.missingTelemetryIsEvaluatedUsingTheServerOfflineCriteriaNo")}</p>
        ) : null}
        <label>
          {t("devices.severity")}{" "}
          <select
            value={draft.severity}
            onChange={(event) =>
              update({ severity: alertSeveritySchema.parse(event.target.value) })
            }
          >
            {Object.values(AlertSeverity).map((value) => (
              <option key={value} value={value}>
                {t(`alerts.severity.${value}`)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.scope")}{" "}
          <select
            value={draft.scopeType}
            onChange={(event) =>
              update({
                scopeType: alertRuleScopeSchema.parse(event.target.value),
                scopeId: null,
                deviceType: null,
              })
            }
          >
            {Object.values(AlertRuleScopeType).map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleScope.${value}`)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {draft.scopeType === AlertRuleScopeType.DEVICE ||
      draft.scopeType === AlertRuleScopeType.LOCATION ? (
        <EntitySelector
          label={
            draft.scopeType === AlertRuleScopeType.DEVICE
              ? t("features.ruleDevice")
              : t("features.ruleLocation")
          }
          value={draft.scopeId || ""}
          onChange={(scopeId) => update({ scopeId })}
          options={
            draft.scopeType === AlertRuleScopeType.DEVICE
              ? devices.map((device) => ({ id: device.id, name: device.name }))
              : locations.map((location) => ({ id: location.id, name: location.name }))
          }
        />
      ) : null}
      {draft.scopeType === AlertRuleScopeType.DEVICE_TYPE ? (
        <label>
          {t("devices.deviceType")}{" "}
          <input
            required
            list="rule-device-types"
            value={draft.deviceType ?? ""}
            onChange={(event) => update({ deviceType: event.target.value })}
          />
          <datalist id="rule-device-types">
            {Array.from(new Set(devices.map((device) => device.type))).map((type) => (
              <option key={type}>{type}</option>
            ))}
          </datalist>
        </label>
      ) : null}
      <fieldset>
        <legend>{t("features.notificationChannels")}</legend>
        {channels.map((channel) => (
          <label className="checkbox-row" key={channel.id}>
            <input
              type="checkbox"
              checked={draft.notificationChannelIds?.includes(channel.id) ?? false}
              onChange={(event) =>
                update({
                  notificationChannelIds: event.target.checked
                    ? [...(draft.notificationChannelIds ?? []), channel.id]
                    : draft.notificationChannelIds?.filter((id) => id !== channel.id),
                })
              }
            />
            {channel.name} · {channel.channelType} ·{" "}
            {channel.enabled ? t("devices.enabled") : t("features.disabled")}
          </label>
        ))}
        {!channels.length ? (
          <p>{t("features.noChannelContextAvailableRuleCanBeSavedWithoutDelivery")}</p>
        ) : null}
      </fieldset>
      <p className="status-note">
        <Trans
          i18nKey="features.ifSatisfiesThenCreateAAlertForAndRoute"
          values={{
            value0: getMetricDefinition(draft.metric).name,
            value1: t(`alerts.ruleCondition.${draft.conditionType}`),
            value2: thresholdRequired
              ? draft.threshold
              : multiplierRequired
                ? `× ${draft.baselineMultiplier}`
                : pointsRequired
                  ? t("alerts.minimumSampleCount", { value: draft.minPoints ?? "?" })
                  : "",
            value3: t(`alerts.severity.${draft.severity}`),
            value4: draft.scopeType.toLowerCase(),
            value5: draft.notificationChannelIds?.length ?? 0,
          }}
        />
      </p>
      <fieldset>
        <legend>{t("features.testInterval")}</legend>
        <TimezoneNote />
        <div className="form-grid-two">
          <label>
            {t("features.testFrom")}{" "}
            <input
              type="datetime-local"
              step="1"
              value={testFrom}
              onChange={(event) => {
                setTestFrom(event.target.value);
                setResult(null);
              }}
            />
          </label>
          <label>
            {t("features.testTo")}{" "}
            <input
              type="datetime-local"
              step="1"
              value={testTo}
              onChange={(event) => {
                setTestTo(event.target.value);
                setResult(null);
              }}
            />
          </label>
        </div>
        <button
          className="ghost-button"
          type="button"
          disabled={busy || !valid || !validInterval}
          onClick={() => void execute(true)}
        >
          {t("features.testRule")}
        </button>
      </fieldset>
      {result ? (
        <p className="status-note" role="status">
          <Trans
            i18nKey="features.testOnlyEvaluationMatchesNoRuleWasCreatedBy"
            values={{
              value0: result.previewTitle,
              value1: result.previewDescription,
              value2: t(`alerts.ruleEvaluation.${result.evaluationStatus}`),
              value3: result.matchCount,
            }}
          />
        </p>
      ) : null}
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      <div className="action-row">
        {onCancel ? (
          <button className="ghost-button" type="button" onClick={onCancel}>
            {t("features.cancelEditing")}
          </button>
        ) : null}
        <button
          className="primary-button"
          disabled={busy || commands.isBlocked(commandKey) || !valid}
        >
          {busy
            ? t("aiAgent.saving")
            : existing
              ? t("features.saveRule")
              : t("features.createRule")}
        </button>
      </div>
    </form>
  );
}
