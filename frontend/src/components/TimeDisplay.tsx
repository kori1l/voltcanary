import { activeLanguage } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
export function TimeDisplay({ value }: { value: string | null | undefined }) {
  const { t } = useTranslation();
  const parsed = value ? new Date(value) : null;
  if (!parsed || Number.isNaN(parsed.getTime())) return <span>{t("components.unknownTime")}</span>;
  return (
    <time dateTime={parsed.toISOString()} title={parsed.toISOString()}>
      {new Intl.DateTimeFormat(activeLanguage(), {
        dateStyle: "medium",
        timeStyle: "short",
      }).format(parsed)}
    </time>
  );
}

export function TimezoneNote() {
  useTranslation();
  return (
    <small className="field-hint">
      <Trans
        i18nKey="components.timesInLocaleAffectsFormattingOnly"
        values={{ value0: Intl.DateTimeFormat().resolvedOptions().timeZone }}
      />
    </small>
  );
}
