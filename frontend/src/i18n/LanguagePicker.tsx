import { useTranslation } from "react-i18next";
import { Language, languages } from ".";

export function LanguagePicker() {
  const { t, i18n } = useTranslation();
  return (
    <label className="language-picker">
      <span>{t("common.language")}</span>
      <select
        value={i18n.resolvedLanguage ?? Language.English}
        onChange={(event) => {
          const language = languages.find((value) => value === event.target.value);
          if (language) void i18n.changeLanguage(language);
        }}
      >
        {languages.map((language) => (
          <option key={language} value={language} lang={language}>
            {t(`common.languageName.${language}`)}
          </option>
        ))}
      </select>
    </label>
  );
}
