import { WidgetType, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { WidgetSettingSection, WidgetSettingType } from "../../../dashboards/widgetSettingContract";
import { useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { MapFieldSelection } from "../../../vehicles/MapFieldSelection";
import { visualizationLabels, type Visualization } from "../model/dashboardVisualization";
import { WidgetPresentationSettings } from "./WidgetPresentationSettings";
import { widgetManifestVisualizations } from "../model/widgetManifestCapabilities";

export function WidgetAppearanceSettings({
  widget,
  manifest,
  onChange,
}: {
  widget: DashboardWidget;
  manifest: WidgetManifest;
  onChange: (widget: DashboardWidget) => void;
}) {
  const { t } = useTranslation();
  const choices = widgetManifestVisualizations(manifest);
  const presentation = (next: Record<string, unknown>) =>
    onChange({ ...widget, presentation: next });
  return (
    <>
      {choices.length ? (
        <section className="dashboard-setting-group" aria-label={t("features.visualization")}>
          <h3>{t("features.visualization")}</h3>
          <label>
            {t("features.visualization")}{" "}
            <select
              value={String(widget.presentation.visualization ?? "legacy")}
              onChange={(event) => {
                const next = { ...widget.presentation };
                if (event.target.value === "legacy") delete next.visualization;
                else next.visualization = event.target.value;
                presentation(next);
              }}
            >
              <option value="legacy">{t("features.defaultPresentation")}</option>
              {choices.map((kind) => (
                <option key={kind} value={kind}>
                  {visualizationLabels[kind as Visualization] ?? kind}
                </option>
              ))}
            </select>
          </label>
        </section>
      ) : null}
      <WidgetPresentationSettings
        manifest={manifest}
        section={WidgetSettingSection.APPEARANCE}
        presentation={widget.presentation}
        onChange={presentation}
      />
      {manifest.capabilities?.settings.some(
        (setting) => setting.type === WidgetSettingType.FIELD_SET && setting.key === "mapFields",
      ) ? (
        <section className="dashboard-setting-group" aria-label={t("features.mapTooltipFields")}>
          <h3>{t("features.mapTooltipFields")}</h3>
          <MapFieldSelection
            deviceIds={widget.binding.deviceIds ?? []}
            selected={
              Array.isArray(widget.presentation.mapFields)
                ? (widget.presentation.mapFields as string[])
                : undefined
            }
            onChange={(fields) => presentation({ ...widget.presentation, mapFields: fields })}
          />
        </section>
      ) : null}
      {widget.type === WidgetType.PREDICTION_EVIDENCE ? (
        <small>
          {t("features.failureRiskRequiresTrainedFailurePredictionEvidenceConfidenceIsNot")}
        </small>
      ) : null}
      {!choices.length &&
      !manifest.capabilities?.settings.some(
        (setting) => setting.section === WidgetSettingSection.APPEARANCE,
      ) ? (
        <p>{t("features.headerAndEvidenceDetailsAreAvailableInGeneral")}</p>
      ) : null}
    </>
  );
}
