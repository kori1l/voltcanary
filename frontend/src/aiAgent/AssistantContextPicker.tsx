import { useTranslation } from "react-i18next";
import { useLocation } from "react-router-dom";
import type { Device } from "../devices/devicesApi";
import { buildAssistantContext } from "./assistantContext";

/** Selects the page or the device that a new conversation is about. */
export function AssistantContextPicker({
  started,
  devices,
  error,
  onSelect,
}: {
  /** The context of a conversation cannot change after its first message. */
  started: boolean;
  devices: Device[];
  error: string | null;
  onSelect: (context: Record<string, string>) => void;
}) {
  const { t } = useTranslation();
  const location = useLocation();
  return (
    <div className="assistant-context-picker">
      <strong>{t("aiAgent.newConversationContext")}</strong>
      {started ? (
        <p>{t("aiAgent.startANewConversationToChangeTheDevice")}</p>
      ) : (
        <>
          <button
            type="button"
            onClick={() => {
              const page = buildAssistantContext(location.pathname, location.search);
              onSelect({
                ...page.searchParams,
                ...(page.deviceId ? { deviceId: page.deviceId } : {}),
              });
            }}
          >
            {t("aiAgent.addCurrentPageContext")}
          </button>
          {error ? <p role="alert">{error}</p> : null}
          {devices.map((device) => (
            <button type="button" key={device.id} onClick={() => onSelect({ deviceId: device.id })}>
              {device.name}
            </button>
          ))}
        </>
      )}
    </div>
  );
}
