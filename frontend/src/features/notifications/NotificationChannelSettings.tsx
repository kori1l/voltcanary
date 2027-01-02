import { codeLabel } from "../../shared/codeLabel";
import { NewNotificationChannel } from "./NewNotificationChannel";
import { CommandPhase, useEntityCommands } from "../../components/useEntityCommands";
import {
  defaultChannelName,
  createNotificationChannelRequestFromDraft,
  NotificationChannelDraft,
  NotificationChannelType,
} from "./notificationChannelForm";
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
import { NotificationChannelOperations } from "./NotificationChannelOperations";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { CommandFeedback } from "../../components/CommandFeedback";
import { markWorkflowDraftSaved } from "../../components/workflowDraftContext";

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
          name: defaultChannelName(current.channelType),
        }));
        markWorkflowDraftSaved("notification-channel");
      },
      refresh: loadChannels,
    });
  }

  async function setChannelEnabled(channel: NotificationChannelResponse, enabled: boolean) {
    await commands.run(`channel:${channel.id}:toggle`, {
      label: enabled
        ? t("features.enableValue", { value0: channel.name })
        : t("features.disableValue", { value0: channel.name }),
      mutate: () =>
        enabled ? enableNotificationChannel(channel.id) : disableNotificationChannel(channel.id),
      onCommitted: (updated) => {
        setChannels((current) => current.map((item) => (item.id === updated.id ? updated : item)));
        setMessage(
          t("features.notificationChannelValue", {
            value0: enabled ? t("features.enabled") : t("features.disabled2"),
          }),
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
      {commands.outcomes["channel:create"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
        <div className="status-note">
          <p>{t("features.reviewMatchingRecordsBeforeCreatingAnotherChannelAMatchingName")}</p>
          {matchingRecords.map((record) => (
            <div key={record.id}>
              <span>
                {record.name} · {codeLabel(record.channelType)} · {record.id}
              </span>
              <button
                type="button"
                className="ghost-button"
                onClick={() => {
                  commands.reconcile("channel:create", record);
                  uncertainCreate.current = null;
                  setMatchingRecords([]);
                  setMessage(t("features.existingChannelConfirmedValue", { value0: record.id }));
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
            {loaded
              ? t("features.valueConfigured", { value0: channels.length })
              : t("features.channelInventoryUnavailable")}
          </p>
        </div>
        <button className="ghost-button" type="button" onClick={() => void loadChannels()}>
          {t("features.refresh")}
        </button>
      </div>
      {message ? <div className="success-message account-message">{message}</div> : null}
      {error ? <div className="error-message account-message">{error}</div> : null}
      <NewNotificationChannel
        draft={draft}
        busy={isBusy}
        onChange={updateDraft}
        onSubmit={addChannel}
      />
      {channels.length > 0 ? (
        <div className="notification-channel-list">
          {channels.map((channel) => (
            <article className="notification-channel-row" key={channel.id}>
              <div className="notification-channel-summary">
                <div>
                  <strong>{channel.name}</strong>
                  <span>
                    {codeLabel(channel.channelType)} -{" "}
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
