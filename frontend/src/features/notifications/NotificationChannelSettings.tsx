import { t } from "../../i18n";
import { useTranslation } from "react-i18next";
import { FormEvent, useEffect, useRef, useState, useEffectEvent } from "react";
import {
  createNotificationChannel,
  deleteNotificationChannel,
  disableNotificationChannel,
  enableNotificationChannel,
  listNotificationChannels,
  NotificationChannelResponse,
} from "../../alerts/notificationsApi";
import {
  createNotificationChannelRequestFromDraft,
  formatEnum,
  NotificationChannelDraft,
  NotificationChannelType,
} from "./notificationChannelForm";
import { NotificationChannelOperations } from "./NotificationChannelOperations";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { CommandFeedback } from "../../components/CommandFeedback";
import { useEntityCommands } from "../../components/useEntityCommands";
import { markWorkflowDraftSaved } from "../../components/workflowDraftContext";

const channelTypes: NotificationChannelType[] = [
  NotificationChannelType.WEBHOOK,
  NotificationChannelType.EMAIL,
  NotificationChannelType.TELEGRAM,
];
const parseModes = ["", "Markdown", "MarkdownV2", "HTML"] as const;

const initialDraft: NotificationChannelDraft = {
  get name() {
    return t("features.opsWebhook");
  },
  channelType: NotificationChannelType.WEBHOOK,
  enabled: true,
  credentialsRef: "",
  webhookUrl: "",
  emailRecipients: "",
  emailCc: "",
  emailBcc: "",
  emailFromAlias: "VoltCanary",
  emailSubjectPrefix: "[VoltCanary]",
  telegramChatId: "",
  telegramParseMode: "",
  telegramDisableWebPagePreview: true,
};

export function NotificationChannelSettings() {
  const { t } = useTranslation();
  const [channels, setChannels] = useState<NotificationChannelResponse[]>([]);
  const [draft, setDraft] = useState<NotificationChannelDraft>(initialDraft);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const commands = useEntityCommands();
  const isBusy = commands.isBlocked("channel:create");
  const uncertainCreate = useRef<{ name: string; type: string; previous: Set<string> } | null>(
    null,
  );
  const [matchingRecords, setMatchingRecords] = useState<NotificationChannelResponse[]>([]);
  const [loaded, setLoaded] = useState(false);
  const confirmation = useActionConfirmation();

  const loadInitial = useEffectEvent(loadChannels);
  useEffect(() => {
    void loadInitial();
  }, []);

  async function loadChannels() {
    setError(null);
    try {
      const records = await listNotificationChannels();
      setChannels(records);
      setLoaded(true);
      const uncertain = uncertainCreate.current;
      if (uncertain)
        setMatchingRecords(
          records.filter(
            (item) =>
              !uncertain.previous.has(item.id) &&
              item.name === uncertain.name &&
              item.channelType === uncertain.type,
          ),
        );
      return true;
    } catch {
      setError(t("features.channelInventoryUnavailableRetryTheReadToRefreshCurrent"));
      return false;
    }
  }

  function updateDraft(update: Partial<NotificationChannelDraft>) {
    setDraft((current) => ({ ...current, ...update }));
  }

  async function addChannel(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    let submitted;
    try {
      submitted = createNotificationChannelRequestFromDraft(draft);
    } catch {
      setError(t("features.reviewTheChannelFieldsProvideItsRequiredDestinationAnd"));
      return;
    }
    uncertainCreate.current = {
      name: submitted.name,
      type: submitted.channelType,
      previous: new Set(channels.map((channel) => channel.id)),
    };
    await commands.run("channel:create", {
      label: t("features.addNotificationChannel"),
      nonIdempotent: true,
      mutate: () => createNotificationChannel(submitted),
      onCommitted: (channel) => {
        uncertainCreate.current = null;
        setMatchingRecords([]);
        setChannels((current) => [channel, ...current.filter((item) => item.id !== channel.id)]);
        setMessage(t("features.notificationChannelAddedValue", { value0: channel.id }));
        setDraft((current) => ({
          ...initialDraft,
          channelType: current.channelType,
          name: `${formatEnum(current.channelType)} channel`,
        }));
        markWorkflowDraftSaved("notification-channel");
      },
      refresh: loadChannels,
    });
  }

  async function setChannelEnabled(channel: NotificationChannelResponse, enabled: boolean) {
    await commands.run(`channel:${channel.id}:toggle`, {
      label: `${channel.name} ${enabled ? "enable" : "disable"}`,
      mutate: () =>
        enabled ? enableNotificationChannel(channel.id) : disableNotificationChannel(channel.id),
      onCommitted: (updated) => {
        setChannels((current) => current.map((item) => (item.id === updated.id ? updated : item)));
        setMessage(
          t("features.notificationChannelValue", { value0: enabled ? "enabled" : "disabled" }),
        );
      },
      refresh: loadChannels,
    });
  }

  async function removeChannel(channel: NotificationChannelResponse) {
    await commands.run(`channel:${channel.id}:delete`, {
      label: t("features.deleteValue", { value0: channel.name }),
      review: async () =>
        (await confirmation.confirm({
          title: t("features.deleteNotificationChannel"),
          object: channel.name,
          impact: t("features.removesThisDeliveryDestinationRulesOrPreferencesReferencingIt"),
        })) !== null,
      mutate: () => deleteNotificationChannel(channel.id),
      onCommitted: () => {
        setChannels((current) => current.filter((item) => item.id !== channel.id));
        setMessage(t("features.notificationChannelDeleted"));
      },
      refresh: loadChannels,
    });
  }

  return (
    <section className="panel notification-channel-panel">
      {confirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["channel:create"]?.phase === "unknown-result" ? (
        <div className="status-note">
          <p>{t("features.reviewMatchingRecordsBeforeCreatingAnotherChannelAMatchingName")}</p>
          {matchingRecords.map((record) => (
            <div key={record.id}>
              <span>
                {record.name} · {record.channelType} · {record.id}
              </span>
              <button
                type="button"
                className="ghost-button"
                onClick={() => {
                  commands.reconcile("channel:create", record);
                  uncertainCreate.current = null;
                  setMatchingRecords([]);
                  setMessage(`Existing channel confirmed: ${record.id}`);
                }}
              >
                {t("features.useMatchingChannel")}
              </button>
            </div>
          ))}
        </div>
      ) : null}
      <div className="section-header">
        <div>
          <h2>{t("features.notificationChannels2")}</h2>
          <p>
            {loaded ? `${channels.length} configured` : t("features.channelInventoryUnavailable")}
          </p>
        </div>
        <button className="ghost-button" type="button" onClick={() => void loadChannels()}>
          {t("features.refresh")}
        </button>
      </div>
      {message ? <div className="success-message account-message">{message}</div> : null}
      {error ? <div className="error-message account-message">{error}</div> : null}
      <form
        className="notification-channel-form notification-channel-form-wide"
        data-draft-id="notification-channel"
        onSubmit={addChannel}
      >
        <label>
          {t("features.channelName")}{" "}
          <input
            value={draft.name}
            onChange={(event) => updateDraft({ name: event.target.value })}
            placeholder={t("features.channelName")}
          />
        </label>
        <label>
          {t("features.channelType")}{" "}
          <select
            aria-label={t("features.channelType")}
            value={draft.channelType}
            onChange={(event) =>
              updateDraft({
                channelType: event.target.value as NotificationChannelType,
                name: `${formatEnum(event.target.value)} channel`,
              })
            }
          >
            {channelTypes.map((channelType) => (
              <option key={channelType} value={channelType}>
                {formatEnum(channelType)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.credentialsRef")}{" "}
          <input
            value={draft.credentialsRef}
            onChange={(event) => updateDraft({ credentialsRef: event.target.value })}
            placeholder={t("features.credentialsRef")}
          />
        </label>
        <p className="field-hint">
          {t("features.referenceTheServerSConfiguredCredentialEnterAReferenceNever")}
        </p>
        <label className="notification-attempt-row notification-enabled-toggle">
          <input
            type="checkbox"
            checked={draft.enabled}
            onChange={(event) => updateDraft({ enabled: event.target.checked })}
          />
          <span>{t("devices.enabled")}</span>
        </label>
        {draft.channelType === NotificationChannelType.WEBHOOK ? (
          <label>
            {t("features.webhookUrl")}{" "}
            <input
              className="notification-provider-field"
              value={draft.webhookUrl}
              onChange={(event) => updateDraft({ webhookUrl: event.target.value })}
              placeholder={t("features.webhookUrl")}
            />
          </label>
        ) : null}
        {draft.channelType === NotificationChannelType.EMAIL ? (
          <>
            <label>
              {t("features.recipients")}{" "}
              <input
                className="notification-provider-field"
                value={draft.emailRecipients}
                onChange={(event) => updateDraft({ emailRecipients: event.target.value })}
                placeholder={t("features.recipients")}
              />
            </label>
            <details className="notification-advanced">
              <summary>{t("features.advancedEmailOptions")}</summary>
              <div className="form-grid-two">
                <label>
                  {t("features.cc")}{" "}
                  <input
                    value={draft.emailCc}
                    onChange={(event) => updateDraft({ emailCc: event.target.value })}
                    placeholder={t("features.cc")}
                  />
                </label>
                <label>
                  {t("features.bcc")}{" "}
                  <input
                    value={draft.emailBcc}
                    onChange={(event) => updateDraft({ emailBcc: event.target.value })}
                    placeholder={t("features.bcc")}
                  />
                </label>
                <label>
                  {t("features.fromAlias")}{" "}
                  <input
                    value={draft.emailFromAlias}
                    onChange={(event) => updateDraft({ emailFromAlias: event.target.value })}
                    placeholder={t("features.fromAlias")}
                  />
                </label>
                <label>
                  {t("features.subjectPrefix")}{" "}
                  <input
                    value={draft.emailSubjectPrefix}
                    onChange={(event) => updateDraft({ emailSubjectPrefix: event.target.value })}
                    placeholder={t("features.subjectPrefix")}
                  />
                </label>
              </div>
            </details>
          </>
        ) : null}
        {draft.channelType === NotificationChannelType.TELEGRAM ? (
          <>
            <label>
              {t("features.telegramChatId")}{" "}
              <input
                className="notification-provider-field"
                value={draft.telegramChatId}
                onChange={(event) => updateDraft({ telegramChatId: event.target.value })}
                placeholder={t("features.telegramChatId")}
              />
            </label>
            <details className="notification-advanced">
              <summary>{t("features.advancedTelegramOptions")}</summary>
              <label>
                {t("features.telegramParseMode")}{" "}
                <select
                  aria-label={t("features.telegramParseMode")}
                  value={draft.telegramParseMode}
                  onChange={(event) =>
                    updateDraft({
                      telegramParseMode: event.target
                        .value as NotificationChannelDraft["telegramParseMode"],
                    })
                  }
                >
                  {parseModes.map((parseMode) => (
                    <option key={parseMode || "none"} value={parseMode}>
                      {parseMode || t("features.plainText")}
                    </option>
                  ))}
                </select>
              </label>
              <label className="notification-attempt-row notification-enabled-toggle">
                <input
                  type="checkbox"
                  checked={draft.telegramDisableWebPagePreview}
                  onChange={(event) =>
                    updateDraft({ telegramDisableWebPagePreview: event.target.checked })
                  }
                />
                <span>{t("features.disableWebPreview")}</span>
              </label>
            </details>
          </>
        ) : null}
        <button className="primary-button" type="submit" disabled={isBusy}>
          {t("features.addChannel")}
        </button>
      </form>
      {channels.length > 0 ? (
        <div className="notification-channel-list">
          {channels.map((channel) => (
            <article className="notification-channel-row" key={channel.id}>
              <div className="notification-channel-summary">
                <div>
                  <strong>{channel.name}</strong>
                  <span>
                    {formatEnum(channel.channelType)} -{" "}
                    {channel.enabled ? t("devices.enabled") : t("features.disabled")}
                  </span>
                </div>
                <div className="action-row">
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() => void setChannelEnabled(channel, !channel.enabled)}
                    disabled={commands.isPending(`channel:${channel.id}:toggle`)}
                  >
                    {channel.enabled ? t("devices.disable") : t("devices.enable")}
                  </button>
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() => void removeChannel(channel)}
                    disabled={commands.isPending(`channel:${channel.id}:delete`)}
                  >
                    {t("devices.delete")}
                  </button>
                </div>
              </div>
              <NotificationChannelOperations channel={channel} />
            </article>
          ))}
        </div>
      ) : loaded ? (
        <div className="empty-state">{t("features.noNotificationChannelsConfigured")}</div>
      ) : null}
    </section>
  );
}
