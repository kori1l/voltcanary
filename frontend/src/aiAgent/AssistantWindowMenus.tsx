import { Check, History, Maximize2, PanelRight, PictureInPicture2 } from "lucide-react";
import { useTranslation } from "react-i18next";
import {
  AssistantWindowMode,
  AssistantWindowPosition,
  type readAssistantWindow,
} from "./assistantWindowState";
import type { useAssistantConversation } from "./useAssistantConversation";

/** Selects how the assistant window is shown and where it is placed. */
export function AssistantLayoutMenu({
  preferences,
  onChange,
  onClose,
}: {
  preferences: ReturnType<typeof readAssistantWindow>;
  onChange: (mode: AssistantWindowMode, position?: AssistantWindowPosition) => void;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="assistant-window-menu" aria-label={t("aiAgent.assistantView")}>
      <small>{t("aiAgent.assistantView")}</small>
      {(
        [
          [AssistantWindowMode.SIDEBAR, t("aiAgent.sidebar"), PanelRight],
          [AssistantWindowMode.FLOATING, t("aiAgent.floatingWindow"), PictureInPicture2],
          [AssistantWindowMode.EXPANDED, t("aiAgent.expand"), Maximize2],
        ] as const
      ).map(([mode, label, Icon]) => (
        <button
          type="button"
          key={mode}
          aria-pressed={preferences.mode === mode}
          onClick={() => {
            onChange(mode);
            onClose();
          }}
        >
          <Icon size={16} />
          {label}
          {preferences.mode === mode ? <Check size={14} /> : null}
        </button>
      ))}
      <hr />
      <small>{t("aiAgent.position")}</small>
      <div className="assistant-position-options">
        {(
          [
            [AssistantWindowPosition.LEFT, t("aiAgent.left")],
            [AssistantWindowPosition.CENTER, t("aiAgent.center")],
            [AssistantWindowPosition.RIGHT, t("aiAgent.right")],
          ] as const
        ).map(([position, label]) => (
          <button
            type="button"
            key={position}
            aria-pressed={preferences.position === position}
            disabled={
              preferences.mode === AssistantWindowMode.EXPANDED ||
              (preferences.mode === AssistantWindowMode.SIDEBAR &&
                position === AssistantWindowPosition.CENTER)
            }
            onClick={() => onChange(preferences.mode, position)}
          >
            {label}
          </button>
        ))}
      </div>
    </div>
  );
}

/** Opens a previous conversation or restores the last task. */
export function AssistantHistoryMenu({
  assistant,
  selectionDisabled,
  locked,
  onClose,
}: {
  assistant: ReturnType<typeof useAssistantConversation>;
  selectionDisabled: boolean;
  locked: boolean;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="assistant-window-menu assistant-history-menu">
      <small>{t("aiAgent.conversations")}</small>
      {assistant.history.map((item) => (
        <button
          type="button"
          key={item.id}
          disabled={selectionDisabled}
          onClick={() => {
            void assistant.select(item.id);
            onClose();
          }}
        >
          <History size={15} />
          {item.title}
        </button>
      ))}
      {assistant.hasMoreHistory ? (
        <button
          type="button"
          disabled={assistant.busy}
          onClick={() => void assistant.moreHistory()}
        >
          {t("aiAgent.loadMore")}
        </button>
      ) : null}
      {!assistant.history.length ? <p>{t("aiAgent.noPreviousConversationsYet")}</p> : null}
      {assistant.canRecover ? (
        <button
          type="button"
          disabled={locked}
          onClick={() => {
            void assistant.recover();
            onClose();
          }}
        >
          {t("aiAgent.restoreLastTask")}
        </button>
      ) : null}
    </div>
  );
}
