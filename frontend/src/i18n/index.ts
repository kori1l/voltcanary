import i18n, { type BackendModule } from "i18next";
import LanguageDetector from "i18next-browser-languagedetector";
import { initReactI18next } from "react-i18next";
import names from "./languages.json";
import en from "./locales/en.json";

/** languages.json lists the supported languages; each one except English also has a catalogue to load. */
export type Language = keyof typeof names;
export const languageNames: Readonly<Record<Language, string>> = names;
const FALLBACK: Language = "en";
function isLanguage(value: string): value is Language {
  return Object.prototype.hasOwnProperty.call(names, value);
}
export const languages = Object.keys(names).filter(isLanguage);

export type MessageKey = keyof typeof en;
export function isMessageKey(value: string): value is MessageKey {
  return Object.prototype.hasOwnProperty.call(en, value);
}

const catalogues = import.meta.glob<{ default: Record<string, string> }>([
  "./locales/*.json",
  "!./locales/en.json",
]);

const catalogueLoader: BackendModule = {
  type: "backend",
  init() {},
  read(language, _namespace, loaded) {
    const load = catalogues[`./locales/${language}.json`];
    if (!load) {
      loaded(new Error(`No catalogue for ${language}`), false);
      return;
    }
    load().then(
      (catalogue) => loaded(null, catalogue.default),
      (failure: Error) => loaded(failure, true),
    );
  },
};

/** Resolves when the texts of the selected language are available; render after it. */
export const languageReady = i18n
  .use(LanguageDetector)
  .use(catalogueLoader)
  .use(initReactI18next)
  .init({
    resources: { [FALLBACK]: { translation: en } },
    partialBundledLanguages: true,
    supportedLngs: languages,
    fallbackLng: FALLBACK,
    load: "languageOnly",
    initAsync: false,
    keySeparator: false,
    interpolation: { escapeValue: false },
    react: { useSuspense: false },
    detection: {
      order: ["localStorage", "navigator"],
      lookupLocalStorage: "voltcanary.language",
      caches: ["localStorage"],
    },
  });

// A translation asks for {{name, lowercase}} itself, because German nouns keep their capital letter.
i18n.services.formatter?.add("lowercase", (value: string, language) =>
  value.toLocaleLowerCase(language),
);

/** The language of the texts on the screen, for requests and for dates, numbers and lists. */
export function activeLanguage(): string {
  return i18n.resolvedLanguage ?? FALLBACK;
}

function updateDocumentLanguage() {
  document.documentElement.lang = activeLanguage();
}
i18n.on("languageChanged", updateDocumentLanguage);
updateDocumentLanguage();

/** For non-React presentation helpers; components subscribe with useTranslation. */
export function t(key: MessageKey, values?: Record<string, unknown>): string {
  return i18n.t(key, values ?? {});
}

export default i18n;
