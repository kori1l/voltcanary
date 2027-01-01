import { Visualization } from "../model/dashboardVisualization";
import { WidgetType, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { CapabilityValueType } from "../../../dashboards/dashboardCapabilityContract";
import { WidgetEvidenceKind, WidgetTimeBasis } from "../../../dashboards/dashboardEvidenceContract";
import { WidgetSettingSection } from "../../../dashboards/widgetSettingContract";
import {
  DashboardScopeMode,
  dashboardScopeModeSchema,
} from "../../../dashboards/dashboardScopeContract";
import { Trans, useTranslation } from "react-i18next";
import { WidgetCalculationSettings } from "./WidgetCalculationSettings";
import { useWidgetMetricOptions } from "./useWidgetMetricOptions";
import { VehicleFieldSelection } from "../../../vehicles/VehicleFieldSelection";
import { VehicleFleetSources } from "../../../vehicles/VehicleFleetSources";
import { useState, useMemo, type ReactNode } from "react";
import { VehicleSourceSelector } from "../../../vehicles/VehicleSourceSelector";
import { Field } from "../../../components/Field";
import { EntitySelector } from "../../../components/EntitySelector";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import {
  dashboardDeviceOptions,
  workspaceDeviceOptions,
  vehicleDeviceOptions,
} from "../model/dashboardEntityOptions";
import { WidgetPresentationSettings } from "./WidgetPresentationSettings";
import { WidgetAppearanceSettings } from "./WidgetAppearanceSettings";
import { ConfiguredRecordsSettings } from "./ConfiguredRecordsSettings";
import {
  isWidgetConfigurationValid,
  widgetDataNeeds,
  type WidgetSeries,
} from "../model/widgetConfigurationRules";
import { RuleMeasureSettings } from "./RuleMeasureSettings";
import { StoredVariableSelector } from "./StoredVariableSelector";
import { ComparisonEquipmentList, SelectedEquipmentList } from "./WidgetEquipmentLists";
import { WidgetEvidenceSetup } from "./WidgetEvidenceSetup";
import { WidgetNavigationSettings } from "./WidgetNavigationSettings";
import type { MessageKey } from "../../../i18n";

const ConfigurationSection = {
  GENERAL: "GENERAL",
  DATA: "DATA",
  CALCULATION: "CALCULATION",
  APPEARANCE: "APPEARANCE",
  NAVIGATION: "NAVIGATION",
  LAYOUT: "LAYOUT",
} as const;
type ConfigurationSection = (typeof ConfigurationSection)[keyof typeof ConfigurationSection];
const sectionLabels = {
  GENERAL: "features.general",
  DATA: "features.data",
  CALCULATION: "features.calculation",
  APPEARANCE: "features.appearance",
  NAVIGATION: "app.navigation",
  LAYOUT: "features.layout",
} as const satisfies Record<ConfigurationSection, MessageKey>;

export function WidgetConfiguration({
  widget,
  manifest,
  onSave,
  onCancel,
  layoutControls,
}: {
  layoutControls?: ReactNode;
  widget: DashboardWidget;
  manifest: WidgetManifest;
  onSave: (widget: DashboardWidget) => void;
  onCancel: () => void;
}) {
  const { t } = useTranslation();
  const initialSeries = Array.isArray(widget.query?.series)
    ? (widget.query.series as WidgetSeries[])
    : [];
  const [draft, setDraft] = useState<DashboardWidget>({
    ...widget,
    binding: widget.binding ?? { mode: DashboardScopeMode.ALL },
    query: { ...widget.query, metric: widget.query?.metric ?? initialSeries[0]?.metric },
    presentation: widget.presentation ?? {},
    navigation: widget.navigation ?? {},
    payload: widget.payload ?? {},
  });
  const [section, setSection] = useState<ConfigurationSection>(
    !manifest.supported && layoutControls
      ? ConfigurationSection.LAYOUT
      : ConfigurationSection.GENERAL,
  );
  const {
    configuredRecords,
    ruleMeasure,
    position: positionWidget,
    metric: needsMetric,
    binding: needsBinding,
  } = widgetDataNeeds(manifest);
  const deviceId = draft.binding.deviceIds?.[0] ?? "";
  const loadDevices = useMemo(
    () =>
      draft.binding.workspaceId && draft.binding.accountId
        ? workspaceDeviceOptions(draft.binding.workspaceId, draft.binding.accountId)
        : positionWidget
          ? vehicleDeviceOptions
          : dashboardDeviceOptions,
    [draft.binding.workspaceId, draft.binding.accountId, positionWidget],
  );
  const configuredEvidence = configuredRecords || ruleMeasure;
  const [fieldCompatible, setFieldCompatible] = useState(true);
  const fieldTypes =
    manifest.capabilities?.visualizationValueTypes?.[
      String(draft.presentation.visualization ?? Visualization.LIST)
    ] ?? manifest.capabilities?.valueTypes;
  const { metrics, metricError, variableOptions, variableError } = useWidgetMetricOptions(
    widget.type,
    draft.binding,
    needsMetric,
  );
  const variableSelection = (Array.isArray(draft.query.series) ? draft.query.series[0] : null) as {
    variableId?: string;
    dataSourceId?: string;
  } | null;
  const selectedVariable = variableOptions.find(
    (item) =>
      item.variableId === variableSelection?.variableId &&
      item.dataSourceId === variableSelection?.dataSourceId,
  );
  const selected = selectedVariable
    ? {
        name: selectedVariable.metricToken,
        unit: selectedVariable.unit,
        displayName: selectedVariable.label,
        type: "number",
        min: -1e12,
        max: 1e12,
      }
    : metrics.find(
        (metric) => metric.name === draft.query.metric && !metric.name.startsWith("var_"),
      );
  const fleetMap = positionWidget && Boolean(draft.query.vehicleSources);
  const invalid = !isWidgetConfigurationValid(draft, manifest, {
    fieldCompatible,
    metricSelected: Boolean(selected),
  });
  function query(patch: Record<string, unknown>) {
    setDraft((prior) => ({ ...prior, query: { ...prior.query, ...patch } }));
  }
  const comparisonSeries = Array.isArray(draft.query.series)
    ? (draft.query.series as WidgetSeries[]).slice(1)
    : [];
  return (
    <form
      className="dashboard-config"
      onSubmit={(event) => {
        event.preventDefault();
        if (invalid) return;
        const series = selectedVariable
          ? [
              {
                deviceId,
                metric: selectedVariable.metricToken,
                variableId: selectedVariable.variableId,
                dataSourceId: selectedVariable.dataSourceId,
              },
            ]
          : [
              { deviceId, metric: selected?.name ?? "" },
              ...comparisonSeries
                .filter((s) => s.deviceId)
                .map((s) => ({ ...s, metric: selected?.name ?? "" })),
            ];
        onSave({
          ...draft,
          binding:
            manifest.resultType === WidgetEvidenceKind.SERIES
              ? { ...draft.binding, deviceIds: [...new Set(series.map((s) => s.deviceId))] }
              : draft.binding,
          query: {
            ...draft.query,
            ...(selected ? { metric: selected.name, unit: selected.unit } : {}),
            ...(manifest.resultType === WidgetEvidenceKind.SERIES ? { series } : {}),
          },
        });
      }}
    >
      <nav className="dashboard-config-sections" aria-label={t("features.panelSettingsSections")}>
        {[
          ConfigurationSection.GENERAL,
          ...(manifest.supported
            ? [
                ConfigurationSection.DATA,
                ...(manifest.timeBasis !== WidgetTimeBasis.NONE && !configuredEvidence
                  ? [ConfigurationSection.CALCULATION]
                  : []),
                ConfigurationSection.APPEARANCE,
                ConfigurationSection.NAVIGATION,
              ]
            : []),
          ...(layoutControls ? [ConfigurationSection.LAYOUT] : []),
        ].map((name) => (
          <button
            type="button"
            key={name}
            className="ghost-button"
            aria-pressed={section === name}
            onClick={() => setSection(name)}
          >
            {t(sectionLabels[name])}
          </button>
        ))}
      </nav>
      {!fieldCompatible ? (
        <p role="alert">
          {t("features.theSelectedFieldIsIncompatibleWithThisVisualizationChooseAnother")}
        </p>
      ) : null}
      <fieldset hidden={section !== ConfigurationSection.GENERAL}>
        <legend>{t("features.general")}</legend>
        <Field label={t("features.widgetTitle")} required>
          {(props) => (
            <input
              {...props}
              value={draft.title}
              maxLength={120}
              onChange={(event) => setDraft({ ...draft, title: event.target.value })}
            />
          )}
        </Field>
        <WidgetPresentationSettings
          manifest={manifest}
          section={WidgetSettingSection.GENERAL}
          presentation={draft.presentation}
          onChange={(presentation) => setDraft({ ...draft, presentation })}
        />
        <small>{t("features.hidingTheTitleAffectsViewingAndPreviewTheEditorKeeps")}</small>
      </fieldset>
      <fieldset hidden={section !== ConfigurationSection.DATA}>
        <legend>{t("features.data")}</legend>
        {configuredRecords ? (
          <ConfiguredRecordsSettings
            widget={draft}
            onChange={(change) => setDraft((prior) => ({ ...prior, ...change }))}
          />
        ) : null}
        {ruleMeasure ? <RuleMeasureSettings draft={draft} setDraft={setDraft} /> : null}
        {manifest.resultType === WidgetEvidenceKind.SERIES &&
        deviceId &&
        !draft.binding.workspaceId ? (
          <StoredVariableSelector
            deviceId={deviceId}
            selected={selectedVariable}
            options={variableOptions}
            error={variableError}
            onQueryChange={query}
          />
        ) : null}
        {manifest.resultType === WidgetEvidenceKind.NOTE ? (
          <label>
            {t("features.contextNote")}{" "}
            <textarea
              maxLength={1000}
              value={String(draft.payload.text ?? "")}
              onChange={(event) =>
                setDraft({ ...draft, payload: { ...draft.payload, text: event.target.value } })
              }
            />
          </label>
        ) : null}
        <label hidden={positionWidget || !needsBinding}>
          {t("features.scope")}{" "}
          <select
            value={draft.binding.mode ?? DashboardScopeMode.ALL}
            onChange={(event) =>
              setDraft({
                ...draft,
                binding: {
                  ...draft.binding,
                  mode: dashboardScopeModeSchema.parse(event.target.value),
                },
              })
            }
          >
            {manifest.capabilities?.binding.modes.map((mode) => (
              <option key={mode} value={mode}>
                {t(`dashboardScope.mode.${mode}`)}
              </option>
            ))}
          </select>
        </label>
        {needsBinding ? (
          fleetMap ? (
            <VehicleFleetSources draft={draft} onChange={setDraft} loadOptions={loadDevices} />
          ) : (
            <EntitySelector
              label={t("features.bindingDevice")}
              options={[]}
              loadOptions={loadDevices}
              value={deviceId}
              onChange={(id) =>
                setDraft({
                  ...draft,
                  binding: {
                    ...draft.binding,
                    mode: DashboardScopeMode.FIXED,
                    deviceIds: id
                      ? [
                          id,
                          ...(!needsMetric && !positionWidget
                            ? (draft.binding.deviceIds ?? [])
                                .slice(1)
                                .filter((other) => other !== id)
                            : []),
                        ]
                      : [],
                  },
                  query: {
                    ...draft.query,
                    metric: undefined,
                    unit: undefined,
                    series: [],
                    sourceId: undefined,
                  },
                })
              }
            />
          )
        ) : null}
        {positionWidget && !fleetMap ? (
          <VehicleSourceSelector
            key={deviceId}
            deviceId={deviceId}
            value={String(draft.query.sourceId ?? "")}
            onChange={(sourceId) => query({ sourceId })}
          />
        ) : null}
        {positionWidget &&
        !manifest.capabilities?.valueTypes.includes(CapabilityValueType.COORDINATES) ? (
          <VehicleFieldSelection
            deviceId={deviceId}
            sourceId={String(draft.query.sourceId ?? "")}
            value={String(draft.presentation.vehicleField ?? "")}
            allowedTypes={fieldTypes}
            widgetType={widget.type}
            visualization={
              widget.type === WidgetType.VEHICLE_TIMELINE
                ? String(draft.presentation.visualization ?? Visualization.LIST)
                : undefined
            }
            onValidityChange={setFieldCompatible}
            onChange={(vehicleField) =>
              setDraft({ ...draft, presentation: { ...draft.presentation, vehicleField } })
            }
          />
        ) : null}
        {needsMetric && !selectedVariable ? (
          <Field
            label={t("features.registeredMetric")}
            required
            error={metricError ?? undefined}
            hint={
              !metrics.length ? t("features.selectADeviceWithRecordedMetricsInTheLast") : undefined
            }
          >
            {(props) => (
              <select
                {...props}
                value={String(draft.query.metric ?? "")}
                onChange={(event) =>
                  query({
                    metric: event.target.value,
                    series: selectedVariable ? [] : draft.query.series,
                  })
                }
              >
                <option value="">{t("features.selectMetric")}</option>
                {draft.query.metric && !selected ? (
                  <option value={String(draft.query.metric)} disabled>
                    {t("features.unavailableMetric")}
                  </option>
                ) : null}
                {metrics
                  .filter((metric) => !metric.name.startsWith("var_"))
                  .map((metric) => (
                    <option key={metric.name} value={metric.name}>
                      {metric.displayName} · {metric.unit}
                    </option>
                  ))}
              </select>
            )}
          </Field>
        ) : null}
        {needsBinding ? (
          <small>
            <Trans
              i18nKey="features.unitsUnavailableMetricsNeverBecomeZero"
              values={{ value0: selected?.unit ?? t("features.asRecordedByTheEvidenceOwner") }}
            />
          </small>
        ) : null}
        {!needsMetric && !positionWidget && draft.binding.mode === DashboardScopeMode.FIXED ? (
          <SelectedEquipmentList draft={draft} onChange={setDraft} loadOptions={loadDevices} />
        ) : null}
        {manifest.resultType === WidgetEvidenceKind.SERIES && !selectedVariable ? (
          <ComparisonEquipmentList
            draft={draft}
            series={comparisonSeries}
            metricSelected={Boolean(selected)}
            onSeriesChange={(series) => query({ series })}
            loadOptions={loadDevices}
          />
        ) : null}
        <WidgetEvidenceSetup
          resultType={manifest.resultType}
          draft={draft}
          deviceId={deviceId}
          onQueryChange={query}
        />
      </fieldset>
      <fieldset hidden={section !== ConfigurationSection.CALCULATION}>
        <WidgetCalculationSettings draft={draft} manifest={manifest} query={query} />
      </fieldset>
      <fieldset hidden={section !== ConfigurationSection.APPEARANCE}>
        <legend>{t("features.appearance")}</legend>
        <WidgetAppearanceSettings widget={draft} manifest={manifest} onChange={setDraft} />
      </fieldset>
      <fieldset hidden={section !== ConfigurationSection.NAVIGATION}>
        <legend>{t("features.drillDown")}</legend>
        <WidgetNavigationSettings
          navigation={draft.navigation}
          deviceId={deviceId}
          onChange={(navigation) => setDraft({ ...draft, navigation })}
        />
      </fieldset>
      {layoutControls ? (
        <div hidden={section !== ConfigurationSection.LAYOUT}>{layoutControls}</div>
      ) : null}
      <div className="action-row" hidden={section === ConfigurationSection.LAYOUT}>
        <button type="submit" className="primary-button" disabled={invalid}>
          {t("features.applyChanges")}
        </button>
        <button type="button" className="ghost-button" onClick={onCancel}>
          {t("components.cancel")}
        </button>
      </div>
    </form>
  );
}
