import { useTranslation } from "react-i18next";
import { activeLanguage, languageNames, languages } from ".";

export function LanguagePicker() {
  const { t, i18n } = useTranslation();
  return (
    <label className="language-picker">
      <span>{t("common.language")}</span>
      <select
        value={activeLanguage()}
        onChange={(event) => {
          const language = languages.find((value) => value === event.target.value);
          if (language) void i18n.changeLanguage(language);
        }}
      >
        {languages.map((language) => (
          <option key={language} value={language} lang={language}>
            {languageNames[language]}
          </option>
        ))}
      </select>
    </label>
  );
}
