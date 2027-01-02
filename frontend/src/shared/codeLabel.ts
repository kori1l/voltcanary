import { isMessageKey, t } from "../i18n";

const messageKey = (code: string) =>
  `code.${code
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, "_")}`;

const readableCode = (code: string) =>
  code
    .toLowerCase()
    .split(/[_\s-]+/)
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");

/** The name of a status, severity, type or other platform code in the selected language. */
export function codeLabel(code: string, fallback = readableCode(code)) {
  const key = messageKey(code);
  return isMessageKey(key) ? t(key) : fallback;
}
