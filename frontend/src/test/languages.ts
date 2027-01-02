import type { Language } from "../i18n";

/** The languages that tests name one by one; tests for every language iterate `languages`. */
export const TestLanguage = {
  English: "en",
  Russian: "ru",
} as const satisfies Record<string, Language>;
