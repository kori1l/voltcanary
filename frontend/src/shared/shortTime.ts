import { activeLanguage } from "../i18n";

/** Hours and minutes of an instant in the selected language. */
export function formatShortTime(value: string) {
  return new Date(value).toLocaleTimeString(activeLanguage(), {
    hour: "numeric",
    minute: "2-digit",
  });
}
