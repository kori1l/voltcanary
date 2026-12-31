import { AlertSeverity } from "../../alerts/alertRuleContract";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { isOneOf } from "../../shared/valueMembership";
import { NotificationChannelType } from "../../alerts/notificationsApi";
import { useTranslation } from "react-i18next";
import { FormEvent, useEffect, useState, useEffectEvent } from "react";
import { useSectionResource } from "../../components/useSectionResource";
import { SectionFeedback } from "../../components/SectionFeedback";
import {
  clearScopedDraft,
  draftScope,
  readScopedDraft,
  saveScopedDraft,
} from "../../components/scopedDrafts";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../components/workflowDraftContext";
import {
  getNotificationPreference,
  NotificationPreferenceResponse,
  updateNotificationPreference,
  listNotificationChannels,
  NotificationChannelResponse,
} from "../../alerts/notificationsApi";

const severityOptions: readonly string[] = [
  AlertSeverity.WARNING,
  AlertSeverity.HIGH,
  AlertSeverity.CRITICAL,
];
const channelTypeOptions = [
  NotificationChannelType.WEBHOOK,
  NotificationChannelType.EMAIL,
  NotificationChannelType.TELEGRAM,
  "SLACK",
  "SMS",
  "PUSH",
];

export function NotificationPreferenceSettings() {
  const { t } = useTranslation();
  const preferenceResource = useSectionResource<NotificationPreferenceResponse>();
  const preference = preferenceResource.data;
  const setPreference = preferenceResource.setData;
  const [enabled, setEnabled] = useState(true);
  const [severities, setSeverities] = useState<string[]>([]);
  const [channelTypes, setChannelTypes] = useState<string[]>([]);
  const [quietHoursStart, setQuietHoursStart] = useState("");
  const [quietHoursEnd, setQuietHoursEnd] = useState("");
  const [timezone, setTimezone] = useState("UTC");
  const [criticalBypassQuietHours, setCriticalBypassQuietHours] = useState(true);
  const [configurableRuleAlertsEnabled, setConfigurableRuleAlertsEnabled] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);
  const [channels, setChannels] = useState<NotificationChannelResponse[] | null>(null);
  const [recovered, setRecovered] = useState(false);
  const fields = {
    enabled,
    severities,
    channelTypes,
    quietHoursStart,
    quietHoursEnd,
    timezone,
    criticalBypassQuietHours,
    configurableRuleAlertsEnabled,
  };
  const scope = preference
    ? draftScope(
        preference.accountId,
        preference.id ?? "notification-preferences",
        preference.updatedAt ?? "legacy",
      )
    : null;
  useWorkflowDraft(recovered, () => {
    clearScopedDraft(scope);
    setRecovered(false);
    if (preference) applyPreference(preference);
  });
  const persistDraft = useEffectEvent(() => {
    if (!preference) return;
    const baseline = {
      enabled: preference.enabled,
      severities: preference.severities ?? [],
      channelTypes: preference.channelTypes ?? [],
      quietHoursStart: preference.quietHoursStart ?? "",
      quietHoursEnd: preference.quietHoursEnd ?? "",
      timezone: preference.timezone || "UTC",
      criticalBypassQuietHours: preference.criticalBypassQuietHours,
      configurableRuleAlertsEnabled: preference.configurableRuleAlertsEnabled ?? false,
    };
    if (JSON.stringify(fields) === JSON.stringify(baseline)) clearScopedDraft(scope);
    else saveScopedDraft(scope, fields, Object.keys(fields));
  });
  useTriggeredEffect([preference, JSON.stringify(fields)], [], () => persistDraft());
  const timezoneOptions = [
    ...new Set([
      timezone,
      "UTC",
      Intl.DateTimeFormat().resolvedOptions().timeZone,
      "Europe/Belgrade",
      "Europe/London",
      "America/New_York",
      "Asia/Tokyo",
    ]),
  ];

  const loadInitialPreference = useEffectEvent(loadPreference);
  useEffect(() => {
    void loadInitialPreference();
    listNotificationChannels()
      .then(setChannels)
      .catch(() => setChannels(null));
  }, []);

  async function loadPreference() {
    setError(null);
    const response = await preferenceResource.load(getNotificationPreference);
    if (response) {
      const saved = readScopedDraft(
        draftScope(
          response.accountId,
          response.id ?? "notification-preferences",
          response.updatedAt ?? "legacy",
        ),
        (value) => {
          if (
            typeof value.enabled !== "boolean" ||
            typeof value.criticalBypassQuietHours !== "boolean" ||
            !Array.isArray(value.severities) ||
            !value.severities.every(
              (item) => typeof item === "string" && severityOptions.includes(item),
            ) ||
            !Array.isArray(value.channelTypes) ||
            !value.channelTypes.every(
              (item) => typeof item === "string" && channelTypeOptions.includes(item),
            ) ||
            typeof value.timezone !== "string"
          )
            return null;
          try {
            new Intl.DateTimeFormat(undefined, { timeZone: value.timezone });
          } catch {
            return null;
          }
          return {
            enabled: value.enabled,
            criticalBypassQuietHours: value.criticalBypassQuietHours,
            severities: value.severities as string[],
            channelTypes: value.channelTypes as string[],
            timezone: value.timezone,
            quietHoursStart: typeof value.quietHoursStart === "string" ? value.quietHoursStart : "",
            quietHoursEnd: typeof value.quietHoursEnd === "string" ? value.quietHoursEnd : "",
            configurableRuleAlertsEnabled:
              typeof value.configurableRuleAlertsEnabled === "boolean"
                ? value.configurableRuleAlertsEnabled
                : (response.configurableRuleAlertsEnabled ?? false),
          };
        },
      );
      applyPreference(response);
      if (saved) {
        setEnabled(saved.enabled);
        setSeverities(saved.severities);
        setChannelTypes(saved.channelTypes);
        setTimezone(saved.timezone);
        setCriticalBypassQuietHours(saved.criticalBypassQuietHours);
        setQuietHoursStart(saved.quietHoursStart);
        setQuietHoursEnd(saved.quietHoursEnd);
        setConfigurableRuleAlertsEnabled(saved.configurableRuleAlertsEnabled);
      }
      setRecovered(Boolean(saved));
    }
  }

  function applyPreference(response: NotificationPreferenceResponse) {
    setPreference(response);
    setEnabled(response.enabled);
    setSeverities(response.severities ?? []);
    setChannelTypes(response.channelTypes ?? []);
    setQuietHoursStart(response.quietHoursStart ?? "");
    setQuietHoursEnd(response.quietHoursEnd ?? "");
    setTimezone(response.timezone || "UTC");
    setCriticalBypassQuietHours(response.criticalBypassQuietHours);
    setConfigurableRuleAlertsEnabled(response.configurableRuleAlertsEnabled ?? false);
  }

  async function savePreference(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isBusy || !preference) return;
    if (Boolean(quietHoursStart) !== Boolean(quietHoursEnd)) {
      setError(t("features.setBothQuietHoursTimesOrClearBoth"));
      return;
    }
    try {
      new Intl.DateTimeFormat(undefined, { timeZone: timezone });
    } catch {
      setError(t("features.chooseAValidIanaTimezone"));
      return;
    }
    setIsBusy(true);
    setMessage(null);
    setError(null);
    try {
      const response = await updateNotificationPreference({
        enabled,
        severities,
        channelTypes,
        quietHoursStart: quietHoursStart || null,
        quietHoursEnd: quietHoursEnd || null,
        timezone: timezone.trim() || "UTC",
        criticalBypassQuietHours,
        ...(configurableRuleAlertsEnabled !== (preference.configurableRuleAlertsEnabled ?? false)
          ? { configurableRuleAlertsEnabled }
          : {}),
      });
      applyPreference(response);
      clearScopedDraft(scope);
      setRecovered(false);
      markWorkflowDraftSaved("notification-preferences");
      setMessage(t("features.notificationPreferencesSaved"));
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("features.failedToSaveNotificationPreferences"),
      );
    } finally {
      setIsBusy(false);
    }
  }

  function toggleSelected(
    value: string,
    selected: boolean,
    current: string[],
    update: (next: string[]) => void,
  ) {
    update(selected ? [...new Set([...current, value])] : current.filter((item) => item !== value));
  }

  return (
    <section className="panel notification-channel-panel">
      <div className="section-header">
        <div>
          <h2>{t("features.notificationPreferences")}</h2>
          <p>
            {preference
              ? t("features.valueRoutingPolicy", { value0: preference.timezone })
              : preferenceResource.status === "loading"
                ? t("features.loadingRoutingPolicy")
                : t("features.routingPolicyUnavailable")}
          </p>
        </div>
        <button
          className="ghost-button"
          type="button"
          onClick={() => void loadPreference()}
          disabled={isBusy}
        >
          {t("features.refresh")}
        </button>
      </div>
      {message ? <div className="success-message account-message">{message}</div> : null}
      <SectionFeedback
        resource={preferenceResource}
        label={t("features.routingPolicy")}
        onRetry={() => void loadPreference()}
      />
      {recovered ? (
        <p role="status">
          {t("features.recoveredNotificationDraftForThisAccountAndServerRevisionReview")}
        </p>
      ) : null}
      {error ? <div className="error-message account-message">{error}</div> : null}
      <form
        className="notification-channel-form"
        data-draft-id="notification-preferences"
        onSubmit={savePreference}
      >
        <label className="notification-attempt-row">
          <input
            type="checkbox"
            checked={enabled}
            onChange={(event) => setEnabled(event.target.checked)}
          />
          <span>{t("features.deliveryEnabled")}</span>
        </label>
        <label className="notification-attempt-row">
          <input
            type="checkbox"
            checked={configurableRuleAlertsEnabled}
            onChange={(event) => setConfigurableRuleAlertsEnabled(event.target.checked)}
            disabled={isBusy || !preference}
          />
          <span>{t("features.notifyForConfigurableRules")}</span>
          <small>{t("features.usesTheChannelsFiltersAndQuietHoursBelow")}</small>
        </label>
        <fieldset className="notification-channel-list">
          <legend>{t("features.severities")}</legend>
          {severityOptions.map((severity) => (
            <label className="notification-attempt-row" key={severity}>
              <input
                type="checkbox"
                checked={severities.includes(severity)}
                onChange={(event) =>
                  toggleSelected(severity, event.target.checked, severities, setSeverities)
                }
              />
              <span>{formatEnum(severity)}</span>
            </label>
          ))}
        </fieldset>
        <fieldset className="notification-channel-list">
          <legend>{t("features.channelTypes")}</legend>
          {channelTypeOptions.map((channelType) => (
            <label className="notification-attempt-row" key={channelType}>
              <input
                type="checkbox"
                checked={channelTypes.includes(channelType)}
                onChange={(event) =>
                  toggleSelected(channelType, event.target.checked, channelTypes, setChannelTypes)
                }
              />
              <span>{formatEnum(channelType)}</span>
              <small>
                {!isOneOf(channelType, [
                  NotificationChannelType.WEBHOOK,
                  NotificationChannelType.EMAIL,
                  NotificationChannelType.TELEGRAM,
                ])
                  ? t("features.noCurrentDeliveryAdapter")
                  : channels === null
                    ? t("features.availabilityUnknown")
                    : channels.some(
                          (channel) => channel.channelType === channelType && channel.enabled,
                        )
                      ? t("features.enabledChannelConfiguredCheckItsHealth")
                      : t("features.noEnabledChannelConfigured")}
              </small>
            </label>
          ))}
        </fieldset>
        <fieldset>
          <legend>{t("features.quietHours")}</legend>
          <div className="form-grid-two">
            <label>
              {t("features.quietHoursStart")}{" "}
              <input
                value={quietHoursStart}
                onChange={(event) => setQuietHoursStart(event.target.value)}
                type="time"
              />
            </label>
            <label>
              {t("features.quietHoursEnd")}{" "}
              <input
                value={quietHoursEnd}
                onChange={(event) => setQuietHoursEnd(event.target.value)}
                type="time"
              />
            </label>
          </div>
          <label>
            {t("features.timezone")}{" "}
            <input
              list="routing-timezones"
              value={timezone}
              onChange={(event) => setTimezone(event.target.value)}
              required
            />
            <datalist id="routing-timezones">
              {timezoneOptions.map((zone) => (
                <option key={zone} value={zone} />
              ))}
            </datalist>
          </label>
          <p>{t("features.timesFollowThisTimezoneIncludingOvernightIntervalsLeaveBothTimes")}</p>
        </fieldset>
        <label className="notification-attempt-row">
          <input
            type="checkbox"
            checked={criticalBypassQuietHours}
            onChange={(event) => setCriticalBypassQuietHours(event.target.checked)}
          />
          <span>{t("features.criticalBypassQuietHours")}</span>
        </label>
        <p className="status-note">
          {enabled
            ? t("features.deliverValueThroughValue", {
                value0: severities.join(", ") || "no selected severities",
                value1: channelTypes.join(", ") || "no selected channel types",
              })
            : t("features.personalDeliveryDisabled")}{" "}
          {quietHoursStart && quietHoursEnd
            ? `Quiet ${quietHoursStart}–${quietHoursEnd} in ${timezone}.`
            : t("features.noQuietHours")}{" "}
          {criticalBypassQuietHours
            ? t("features.criticalAlertsCanBypassQuietHours")
            : t("features.quietHoursAlsoApplyToCriticalAlerts")}
        </p>
        <button className="primary-button" type="submit" disabled={isBusy || !preference}>
          {t("features.savePreferences")}
        </button>
      </form>
    </section>
  );
}

function formatEnum(value: string) {
  return value
    .toLowerCase()
    .split(/[_\s-]+/)
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}
