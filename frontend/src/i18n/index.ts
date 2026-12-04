import i18n from "i18next";
import LanguageDetector from "i18next-browser-languagedetector";
import { initReactI18next } from "react-i18next";
import en from "./locales/en.json";
import ru from "./locales/ru.json";

export const Language = { English: "en", Russian: "ru" } as const;
export type Language = (typeof Language)[keyof typeof Language];
export type MessageKey = keyof typeof en;
export function isMessageKey(value: string): value is MessageKey {
  return Object.prototype.hasOwnProperty.call(en, value);
}
export const languages = Object.values(Language);

void i18n
  .use(LanguageDetector)
  .use(initReactI18next)
  .init({
    resources: { en: { translation: en }, ru: { translation: ru } },
    supportedLngs: languages,
    fallbackLng: Language.English,
    load: "languageOnly",
    initAsync: false,
    keySeparator: false,
    interpolation: { escapeValue: false },
    detection: {
      order: ["localStorage", "navigator"],
      lookupLocalStorage: "voltcanary.language",
      caches: ["localStorage"],
    },
  });

function updateDocumentLanguage() {
  document.documentElement.lang = i18n.resolvedLanguage ?? Language.English;
}
i18n.on("languageChanged", updateDocumentLanguage);
updateDocumentLanguage();

/** For non-React presentation helpers; components subscribe with useTranslation. */
export function t(key: MessageKey, values?: Record<string, unknown>): string {
  return i18n.t(key, values ?? {});
}

export default i18n;
