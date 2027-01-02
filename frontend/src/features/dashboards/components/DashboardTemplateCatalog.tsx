import { timePresetNames } from "../../../dashboards/dashboardTimeContract";
import { useState } from "react";
import { Trans, useTranslation } from "react-i18next";
import { SUPPORTED_TEMPLATE_VERSION, type DashboardTemplate } from "../model/dashboardTemplates";

/** Searchable list of dashboard templates grouped by business task. */
export function DashboardTemplateCatalog({
  templates,
  error,
  onBind,
}: {
  templates: DashboardTemplate[];
  error: string | null;
  onBind: (template: DashboardTemplate) => void;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useState("");
  return (
    <>
      <h2>{t("features.startFromABusinessTask")}</h2>
      <p>{t("features.optionalTaskGuidanceCafStoreLaundryPropertyWorkshopItService")}</p>
      <label>
        {t("features.searchTaskTemplates")}{" "}
        <input
          type="search"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          maxLength={100}
        />
      </label>
      {error ? <p role="alert">{error}</p> : null}
      <div className="dashboard-template-catalog">
        {templates
          .filter((template) =>
            `${template.title} ${template.task} ${template.persona} ${template.segments.join(" ")}`
              .toLowerCase()
              .includes(search.toLowerCase()),
          )
          .map((template) => (
            <article key={`${template.id}-${template.version}`}>
              <h3>
                <Trans
                  i18nKey="features.v3"
                  values={{ value0: template.title, value1: template.version }}
                />
              </h3>
              <div
                className="dashboard-template-thumbnail"
                aria-label={t("features.valueLayoutPreview", { value0: template.title })}
              >
                {template.panels.map((panel) => (
                  <span key={panel.key}>{panel.title}</span>
                ))}
              </div>
              <p>
                {template.task} · {template.persona} · {t(timePresetNames[template.period])}
              </p>
              <p>{template.explanation}</p>
              <button
                className="ghost-button"
                disabled={!template.available || template.version !== SUPPORTED_TEMPLATE_VERSION}
                onClick={() => onBind(template)}
              >
                <Trans i18nKey="features.bind2" values={{ value0: template.title }} />
              </button>
              {template.version !== SUPPORTED_TEMPLATE_VERSION ? (
                <p>{t("features.thisVersionIsUnsupportedUseAnAvailableVersion1Snapshot")}</p>
              ) : null}
            </article>
          ))}
      </div>
    </>
  );
}
