import { isOneOf } from "../shared/valueMembership";

export const AssistantWindowMode = {
  FLOATING: "floating",
  SIDEBAR: "sidebar",
  EXPANDED: "expanded",
} as const;
export type AssistantWindowMode = (typeof AssistantWindowMode)[keyof typeof AssistantWindowMode];
export const AssistantWindowPosition = {
  LEFT: "left",
  CENTER: "center",
  RIGHT: "right",
} as const;
export type AssistantWindowPosition =
  (typeof AssistantWindowPosition)[keyof typeof AssistantWindowPosition];
export interface AssistantWindowPreferences {
  mode: AssistantWindowMode;
  position: AssistantWindowPosition;
}
const storageKey = "voltcanary.assistant.window.v1";
export function readAssistantWindow(): AssistantWindowPreferences {
  try {
    const value = JSON.parse(localStorage.getItem(storageKey) ?? "null");
    return {
      mode: isOneOf(value?.mode, Object.values(AssistantWindowMode))
        ? value.mode
        : AssistantWindowMode.FLOATING,
      position: isOneOf(value?.position, Object.values(AssistantWindowPosition))
        ? value.position
        : AssistantWindowPosition.RIGHT,
    };
  } catch {
    return { mode: AssistantWindowMode.FLOATING, position: AssistantWindowPosition.RIGHT };
  }
}
export function saveAssistantWindow(value: AssistantWindowPreferences) {
  try {
    localStorage.setItem(storageKey, JSON.stringify(value));
  } catch {
    /* Presentation still works when storage is disabled. */
  }
}
export function openAssistant() {
  window.dispatchEvent(new Event("voltcanary:open-assistant"));
}
