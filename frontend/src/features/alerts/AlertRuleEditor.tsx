import { codeLabel } from "../../shared/codeLabel";
import { CommandPhase, useEntityCommands } from "../../components/useEntityCommands";
import {
  AlertRuleScopeType,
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
  testAlertRule,
  updateAlertRule,
  listAlertRules,
  alertRulePageSize,
} from "../../alerts/alertRulesApi";
import { NotificationChannelResponse } from "../../alerts/notificationsApi";
import { Device, Location } from "../../devices/devicesApi";
import { AlertRuleFields } from "./AlertRuleFields";
import {
  alertRulePayload,
  initialAlertRuleDraft,
  isAlertRuleDraftValid,
  ruleRequirements,
} from "./alertRuleDraftRules";
import { getMetricDefinition } from "../telemetry/model/telemetry.utils";
import { TimezoneNote } from "../../components/TimeDisplay";
import { draftScope, sessionUserId } from "../../components/scopedDrafts";
import { useScopedDraftValue } from "../../components/useScopedDraftValue";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../components/workflowDraftContext";
import { CommandFeedback } from "../../components/CommandFeedback";
import { PageNavigation } from "../../components/PageNavigation";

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
  const initial = initialAlertRuleDraft(existing, { metric, deviceId });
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
  const { thresholdRequired, multiplierRequired, pointsRequired } = ruleRequirements(draft);
  const valid = isAlertRuleDraftValid(draft);
  const validInterval =
    Number.isFinite(Date.parse(testFrom)) &&
    Number.isFinite(Date.parse(testTo)) &&
    Date.parse(testFrom) < Date.parse(testTo);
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
            rule: alertRulePayload(draft),
            from: new Date(testFrom).toISOString(),
            to: new Date(testTo).toISOString(),
          }),
        );
      else {
        await commands.run(commandKey, {
          label: existing ? t("features.saveRule") : t("features.createRule"),
          nonIdempotent: !existing,
          mutate: () =>
            existing
              ? updateAlertRule(existing.id, alertRulePayload(draft))
              : createAlertRule(alertRulePayload(draft)),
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
      {commands.outcomes[commandKey]?.phase === CommandPhase.UNKNOWN_RESULT ? (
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
              void readMatching(offset / alertRulePageSize).catch(() => {
                // readMatching has already shown the error.
              });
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
      <AlertRuleFields draft={draft} devices={devices} locations={locations} onChange={update} />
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
            {channel.name} · {codeLabel(channel.channelType)} ·{" "}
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
            value4: codeLabel(draft.scopeType),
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
