import { codeLabel } from "../../shared/codeLabel";
import type { FormEvent } from "react";
import { useTranslation } from "react-i18next";
import {
  defaultChannelName,
  NotificationChannelType,
  type NotificationChannelDraft,
} from "./notificationChannelForm";

const channelTypes = Object.values(NotificationChannelType);
const parseModes = ["", "Markdown", "MarkdownV2", "HTML"] as const;

/** Fields of a new channel. Each provider shows its own destination and options. */
export function NewNotificationChannel({
  draft,
  busy,
  onChange,
  onSubmit,
}: {
  draft: NotificationChannelDraft;
  busy: boolean;
  onChange: (values: Partial<NotificationChannelDraft>) => void;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
}) {
  const { t } = useTranslation();
  return (
    <form
      className="notification-channel-form notification-channel-form-wide"
      data-draft-id="notification-channel"
      onSubmit={onSubmit}
    >
      <label>
        {t("features.channelName")}{" "}
        <input
          value={draft.name}
          onChange={(event) => onChange({ name: event.target.value })}
          placeholder={t("features.channelName")}
        />
      </label>
      <label>
        {t("features.channelType")}{" "}
        <select
          aria-label={t("features.channelType")}
          value={draft.channelType}
          onChange={(event) =>
            onChange({
              channelType: event.target.value as NotificationChannelType,
              name: defaultChannelName(event.target.value as NotificationChannelType),
            })
          }
        >
          {channelTypes.map((channelType) => (
            <option key={channelType} value={channelType}>
              {codeLabel(channelType)}
            </option>
          ))}
        </select>
      </label>
      <label>
        {t("features.credentialsRef")}{" "}
        <input
          value={draft.credentialsRef}
          onChange={(event) => onChange({ credentialsRef: event.target.value })}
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
          onChange={(event) => onChange({ enabled: event.target.checked })}
        />
        <span>{t("devices.enabled")}</span>
      </label>
      {draft.channelType === NotificationChannelType.WEBHOOK ? (
        <label>
          {t("features.webhookUrl")}{" "}
          <input
            className="notification-provider-field"
            value={draft.webhookUrl}
            onChange={(event) => onChange({ webhookUrl: event.target.value })}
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
              onChange={(event) => onChange({ emailRecipients: event.target.value })}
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
                  onChange={(event) => onChange({ emailCc: event.target.value })}
                  placeholder={t("features.cc")}
                />
              </label>
              <label>
                {t("features.bcc")}{" "}
                <input
                  value={draft.emailBcc}
                  onChange={(event) => onChange({ emailBcc: event.target.value })}
                  placeholder={t("features.bcc")}
                />
              </label>
              <label>
                {t("features.fromAlias")}{" "}
                <input
                  value={draft.emailFromAlias}
                  onChange={(event) => onChange({ emailFromAlias: event.target.value })}
                  placeholder={t("features.fromAlias")}
                />
              </label>
              <label>
                {t("features.subjectPrefix")}{" "}
                <input
                  value={draft.emailSubjectPrefix}
                  onChange={(event) => onChange({ emailSubjectPrefix: event.target.value })}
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
              onChange={(event) => onChange({ telegramChatId: event.target.value })}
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
                  onChange({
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
                  onChange({ telegramDisableWebPagePreview: event.target.checked })
                }
              />
              <span>{t("features.disableWebPreview")}</span>
            </label>
          </details>
        </>
      ) : null}
      <button className="primary-button" type="submit" disabled={busy}>
        {t("features.addChannel")}
      </button>
    </form>
  );
}
