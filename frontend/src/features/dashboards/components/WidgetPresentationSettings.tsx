import {
  WidgetSettingType,
  WidgetSettingSection,
  WidgetAutoBooleanValue,
  widgetAutoBooleanValueSchema,
} from "../../../dashboards/widgetSettingContract";
import { isMessageKey, t } from "../../../i18n";
import { useTranslation } from "react-i18next";
import type {
  WidgetManifest,
  WidgetPresentationSetting,
} from "../../../dashboards/dashboardQueriesApi";

// Common controls also remain available for an unknown/older widget manifest.
const commonSettings: WidgetPresentationSetting[] = [
  {
    key: "showTitle",
    type: WidgetSettingType.BOOLEAN,
    section: WidgetSettingSection.GENERAL,
    get group() {
      return t("features.header");
    },
    get label() {
      return t("features.showPanelTitle");
    },
    defaultValue: false,
    choices: [],
    maxLength: null,
  },
  {
    key: "showDetails",
    type: WidgetSettingType.BOOLEAN,
    section: WidgetSettingSection.GENERAL,
    get group() {
      return t("features.evidenceDetails");
    },
    get label() {
      return t("features.showMeasurementDetailsBelowThePanel");
    },
    defaultValue: false,
    choices: [],
    maxLength: null,
  },
];

export function WidgetPresentationSettings({
  manifest,
  section,
  presentation,
  onChange,
}: {
  manifest: WidgetManifest;
  section: WidgetSettingSection;
  presentation: Record<string, unknown>;
  onChange: (presentation: Record<string, unknown>) => void;
}) {
  const { t: translate } = useTranslation();
  function catalogueText(key: string | null | undefined, fallback: string): string {
    return key != null && isMessageKey(key) ? translate(key, { defaultValue: fallback }) : fallback;
  }
  const settings = (manifest.capabilities?.settings ?? commonSettings)
    .filter(
      (setting) => setting.section === section && setting.type !== WidgetSettingType.FIELD_SET,
    )
    .map((setting) => ({
      ...setting,
      groupIdentity: setting.groupKey ?? setting.group,
      group: catalogueText(setting.groupKey, setting.group),
      label: catalogueText(setting.labelKey, setting.label),
      choices: setting.choices.map((choice) => ({
        ...choice,
        label: catalogueText(choice.labelKey, choice.label),
      })),
    }));
  const groups = [...new Map(settings.map((setting) => [setting.groupIdentity, setting.group]))];
  function change(key: string, value: unknown) {
    const next = { ...presentation };
    if (value === undefined) delete next[key];
    else next[key] = value;
    onChange(next);
  }
  return (
    <>
      {groups.map(([groupIdentity, group]) => (
        <section className="dashboard-setting-group" key={groupIdentity} aria-label={group}>
          <h3>{group}</h3>
          {settings
            .filter((setting) => setting.groupIdentity === groupIdentity)
            .map((setting) => {
              const value = presentation[setting.key] ?? setting.defaultValue;
              if (setting.type === WidgetSettingType.BOOLEAN)
                return (
                  <label className="dashboard-presentation-toggle" key={setting.key}>
                    <input
                      type="checkbox"
                      checked={value === true}
                      onChange={(event) => change(setting.key, event.target.checked)}
                    />
                    {setting.label}
                  </label>
                );
              if (setting.type === WidgetSettingType.AUTO_BOOLEAN)
                return (
                  <label key={setting.key}>
                    {setting.label}
                    <select
                      value={
                        presentation[setting.key] == null
                          ? WidgetAutoBooleanValue.AUTO
                          : String(presentation[setting.key])
                      }
                      onChange={(event) =>
                        change(setting.key, widgetAutoBooleanValueSchema.parse(event.target.value))
                      }
                    >
                      {setting.choices.map((choice) => (
                        <option key={choice.value} value={choice.value}>
                          {choice.label}
                        </option>
                      ))}
                    </select>
                  </label>
                );
              if (setting.type === WidgetSettingType.SELECT)
                return (
                  <label key={setting.key}>
                    {setting.label}
                    <select
                      value={String(value ?? "")}
                      onChange={(event) => change(setting.key, event.target.value)}
                    >
                      {setting.choices.map((choice) => (
                        <option key={choice.value} value={choice.value}>
                          {choice.label}
                        </option>
                      ))}
                    </select>
                  </label>
                );
              return (
                <label key={setting.key}>
                  {setting.label}
                  <input
                    maxLength={setting.maxLength ?? undefined}
                    value={String(value ?? "")}
                    onChange={(event) => change(setting.key, event.target.value || undefined)}
                  />
                </label>
              );
            })}
        </section>
      ))}
    </>
  );
}
