import { ResourceStatus, useSectionResource } from "../../components/useSectionResource";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import { useTranslation } from "react-i18next";
import { FormEvent, useEffect, useState, useEffectEvent } from "react";
import { SectionFeedback } from "../../components/SectionFeedback";
import { clearScopedDraft, readScopedDraft, saveScopedDraft } from "../../components/scopedDrafts";
import { markWorkflowDraftSaved, useWorkflowDraft } from "../../components/workflowDraftContext";
import {
  getNotificationPreference,
  listNotificationChannels,
  NotificationChannelResponse,
  NotificationPreferenceResponse,
  updateNotificationPreference,
} from "../../alerts/notificationsApi";
import {
  channelTypeOptions,
  DEFAULT_TIMEZONE,
  deliverableChannelTypes,
  initialPreferenceFields,
  isKnownTimezone,
  parsePreferenceDraft,
  preferenceDraftScope,
  preferenceFields,
  preferenceRequest,
  severityOptions,
  type NotificationPreferenceFields,
} from "./notificationPreferenceFields";

export function NotificationPreferenceSettings() {
  const { t } = useTranslation();
  const preferenceResource = useSectionResource<NotificationPreferenceResponse>();
  const preference = preferenceResource.data;
  const [fields, setFields] = useState(initialPreferenceFields);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);
  const [channels, setChannels] = useState<NotificationChannelResponse[] | null>(null);
  const [recovered, setRecovered] = useState(false);
  const {
    enabled,
    severities,
    channelTypes,
    quietHoursStart,
    quietHoursEnd,
    timezone,
    criticalBypassQuietHours,
    configurableRuleAlertsEnabled,
  } = fields;
  const scope = preference ? preferenceDraftScope(preference) : null;
  useWorkflowDraft(recovered, () => {
    clearScopedDraft(scope);
    setRecovered(false);
    if (preference) applyPreference(preference);
  });
  const persistDraft = useEffectEvent(() => {
    if (!preference) return;
    if (JSON.stringify(fields) === JSON.stringify(preferenceFields(preference)))
      clearScopedDraft(scope);
    else saveScopedDraft(scope, fields, Object.keys(fields));
  });
  useTriggeredEffect([preference, JSON.stringify(fields)], [], () => persistDraft());
  const timezoneOptions = [
    ...new Set([
      timezone,
      DEFAULT_TIMEZONE,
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

  function change(values: Partial<NotificationPreferenceFields>) {
    setFields((current) => ({ ...current, ...values }));
  }

  async function loadPreference() {
    setError(null);
    const response = await preferenceResource.load(getNotificationPreference);
    if (!response) return;
    const saved = readScopedDraft(preferenceDraftScope(response), (value) =>
      parsePreferenceDraft(value, response),
    );
    applyPreference(response);
    if (saved) setFields(saved);
    setRecovered(Boolean(saved));
  }

  function applyPreference(response: NotificationPreferenceResponse) {
    preferenceResource.setData(response);
    setFields(preferenceFields(response));
  }

  async function savePreference(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isBusy || !preference) return;
    if (Boolean(quietHoursStart) !== Boolean(quietHoursEnd)) {
      setError(t("features.setBothQuietHoursTimesOrClearBoth"));
      return;
    }
    if (!isKnownTimezone(timezone)) {
      setError(t("features.chooseAValidIanaTimezone"));
      return;
    }
    setIsBusy(true);
    setMessage(null);
    setError(null);
    try {
      const response = await updateNotificationPreference(preferenceRequest(fields, preference));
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

  return (
    <section className="panel notification-channel-panel">
      <div className="section-header">
        <div>
          <h2>{t("features.notificationPreferences")}</h2>
          <p>
            {preference
              ? t("features.valueRoutingPolicy", { value0: preference.timezone })
              : preferenceResource.status === ResourceStatus.LOADING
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
            onChange={(event) => change({ enabled: event.target.checked })}
          />
          <span>{t("features.deliveryEnabled")}</span>
        </label>
        <label className="notification-attempt-row">
          <input
            type="checkbox"
            checked={configurableRuleAlertsEnabled}
            onChange={(event) => change({ configurableRuleAlertsEnabled: event.target.checked })}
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
                  change({ severities: toggled(severities, severity, event.target.checked) })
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
                  change({ channelTypes: toggled(channelTypes, channelType, event.target.checked) })
                }
              />
              <span>{formatEnum(channelType)}</span>
              <small>
                {!deliverableChannelTypes.includes(channelType)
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
                onChange={(event) => change({ quietHoursStart: event.target.value })}
                type="time"
              />
            </label>
            <label>
              {t("features.quietHoursEnd")}{" "}
              <input
                value={quietHoursEnd}
                onChange={(event) => change({ quietHoursEnd: event.target.value })}
                type="time"
              />
            </label>
          </div>
          <label>
            {t("features.timezone")}{" "}
            <input
              list="routing-timezones"
              value={timezone}
              onChange={(event) => change({ timezone: event.target.value })}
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
            onChange={(event) => change({ criticalBypassQuietHours: event.target.checked })}
          />
          <span>{t("features.criticalBypassQuietHours")}</span>
        </label>
        <p className="status-note">
          {enabled
            ? t("features.deliverValueThroughValue", {
                value0: severities.join(", ") || t("features.noSelectedSeverities"),
                value1: channelTypes.join(", ") || t("features.noSelectedChannelTypes"),
              })
            : t("features.personalDeliveryDisabled")}{" "}
          {quietHoursStart && quietHoursEnd
            ? t("features.quietValueValueInValue", {
                value0: quietHoursStart,
                value1: quietHoursEnd,
                value2: timezone,
              })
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

function toggled(current: string[], value: string, selected: boolean) {
  return selected ? [...new Set([...current, value])] : current.filter((item) => item !== value);
}

function formatEnum(value: string) {
  return value
    .toLowerCase()
    .split(/[_\s-]+/)
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}
