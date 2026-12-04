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
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import {
  dashboardDeviceOptions,
  workspaceDeviceOptions,
  vehicleDeviceOptions,
} from "../model/dashboardEntityOptions";
import { EnergyMeterSetup } from "./EnergyMeterSetup";
import { EnergyTariffSetup } from "./EnergyTariffSetup";
import { OperationalFactsSetup } from "./OperationalFactsSetup";
import { WidgetPresentationSettings } from "./WidgetPresentationSettings";
import { WidgetAppearanceSettings } from "./WidgetAppearanceSettings";
import { ConfiguredRecordsSettings } from "./ConfiguredRecordsSettings";
import { configuredRecordsSelection } from "../model/configuredRecordsQuery";
import { RuleMeasurePicker } from "./RuleMeasurePicker";
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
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
    ? (widget.query.series as { deviceId: string; metric: string }[])
    : [];
  const [draft, setDraft] = useState<DashboardWidget>({
    ...widget,
    binding: widget.binding ?? { mode: DashboardScopeMode.ALL },
    query: { ...widget.query, metric: widget.query?.metric ?? initialSeries[0]?.metric },
    presentation: widget.presentation ?? {},
    navigation: widget.navigation ?? {},
    payload: widget.payload ?? {},
  });
  const [section, setSection] = useState(
    !manifest.supported && layoutControls ? "Layout" : "General",
  );
  const positionWidget = manifest.capabilities?.binding.sourceRequired === true;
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
  const needsMetric = manifest.capabilities?.binding.metricRequired === true;
  const configuredRecords = manifest.resultType === "CONFIGURED_RECORDS";
  const ruleMeasure = manifest.resultType === "RULE_WINDOW_RESULT";
  const configuredEvidence = configuredRecords || ruleMeasure;
  const needsBinding = !configuredEvidence && manifest.capabilities?.dataKind !== "OPERATOR_TEXT";
  const [fieldCompatible, setFieldCompatible] = useState(true);
  const fieldTypes =
    manifest.capabilities?.visualizationValueTypes?.[
      String(draft.presentation.visualization ?? "list")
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
  const fleetSources = draft.query.vehicleSources as Record<string, string> | undefined;
  const fleetMap = positionWidget && !!fleetSources;
  const invalidRecords =
    configuredRecords &&
    (Boolean(draft.binding.workspaceId) || !configuredRecordsSelection(draft.query).columns.length);
  const invalidMeasure =
    ruleMeasure &&
    (Boolean(draft.binding.workspaceId) ||
      !uuid.test(String(draft.query.epoch ?? "")) ||
      !uuid.test(String(draft.query.measure ?? "")));
  const invalid =
    (needsBinding && !manifest.capabilities) ||
    (needsBinding &&
      !!manifest.capabilities &&
      !manifest.capabilities.binding.modes.includes(
        draft.binding.mode ?? DashboardScopeMode.ALL,
      )) ||
    (needsBinding &&
      (draft.binding.deviceIds?.length ?? 0) > (manifest.capabilities?.binding.maxDevices ?? 0)) ||
    invalidRecords ||
    invalidMeasure ||
    !fieldCompatible ||
    (positionWidget &&
      !manifest.capabilities?.valueTypes.includes("coordinates") &&
      (!draft.presentation.vehicleField || (draft.binding.deviceIds?.length ?? 0) !== 1)) ||
    (positionWidget &&
      (!deviceId ||
        (fleetMap
          ? (draft.binding.deviceIds ?? []).some((id) => !fleetSources?.[id])
          : !draft.query.sourceId) ||
        draft.binding.mode !== DashboardScopeMode.FIXED)) ||
    (needsMetric && (!selected || !deviceId)) ||
    (draft.binding.mode === DashboardScopeMode.FIXED &&
      ((draft.binding.deviceIds ?? []).some((id) => !id) ||
        new Set(draft.binding.deviceIds).size !== (draft.binding.deviceIds?.length ?? 0)));
  function query(patch: Record<string, unknown>) {
    setDraft((prior) => ({ ...prior, query: { ...prior.query, ...patch } }));
  }
  const comparisonSeries = Array.isArray(draft.query.series)
    ? (draft.query.series as { deviceId: string; metric: string }[]).slice(1)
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
                .map((s) => ({ ...s, metric: selected!.name })),
            ];
        onSave({
          ...draft,
          binding:
            manifest.resultType === "SERIES"
              ? { ...draft.binding, deviceIds: [...new Set(series.map((s) => s.deviceId))] }
              : draft.binding,
          query: {
            ...draft.query,
            ...(selected ? { metric: selected.name, unit: selected.unit } : {}),
            ...(manifest.resultType === "SERIES" ? { series } : {}),
          },
        });
      }}
    >
      <nav className="dashboard-config-sections" aria-label={t("features.panelSettingsSections")}>
        {[
          "General",
          ...(manifest.supported
            ? [
                "Data",
                ...(manifest.timeBasis !== "NONE" && !configuredEvidence ? ["Calculation"] : []),
                "Appearance",
                "Navigation",
              ]
            : []),
          ...(layoutControls ? ["Layout"] : []),
        ].map((name) => (
          <button
            type="button"
            key={name}
            className="ghost-button"
            aria-pressed={section === name}
            onClick={() => setSection(name)}
          >
            {name}
          </button>
        ))}
      </nav>
      {!fieldCompatible ? (
        <p role="alert">
          {t("features.theSelectedFieldIsIncompatibleWithThisVisualizationChooseAnother")}
        </p>
      ) : null}
      <fieldset hidden={section !== "General"}>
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
      <fieldset hidden={section !== "Data"}>
        <legend>{t("features.data")}</legend>
        {configuredRecords ? (
          <ConfiguredRecordsSettings
            widget={draft}
            onChange={(change) => setDraft((prior) => ({ ...prior, ...change }))}
          />
        ) : null}
        {ruleMeasure ? (
          <>
            {(
              [
                { key: "epoch", label: t("features.deploymentId") },
                { key: "measure", label: t("features.storedMeasureId") },
              ] as const
            ).map(({ key, label }) => (
              <label key={key}>
                {label}
                <input
                  value={String(draft.query[key] ?? "")}
                  onChange={(event) => {
                    const value = event.target.value.trim().toLowerCase();
                    setDraft((prior) => ({
                      ...prior,
                      query:
                        key === "epoch"
                          ? { epoch: value, measure: "" }
                          : { epoch: prior.query.epoch ?? "", measure: value },
                    }));
                  }}
                />
              </label>
            ))}
            {!draft.binding.workspaceId && uuid.test(String(draft.query.epoch ?? "")) ? (
              <RuleMeasurePicker
                key={String(draft.query.epoch)}
                epoch={String(draft.query.epoch)}
                onSelect={(measure) =>
                  setDraft((prior) => ({ ...prior, query: { epoch: prior.query.epoch, measure } }))
                }
              />
            ) : null}
          </>
        ) : null}
        {manifest.resultType === "SERIES" && deviceId && !draft.binding.workspaceId ? (
          <label>
            {t("features.storedVariableAndSource")}{" "}
            <select
              value={
                selectedVariable
                  ? selectedVariable.variableId + ":" + selectedVariable.dataSourceId
                  : ""
              }
              onChange={(event) => {
                const variable = variableOptions.find(
                  (item) => item.variableId + ":" + item.dataSourceId === event.target.value,
                );
                query(
                  variable
                    ? {
                        metric: variable.metricToken,
                        unit: variable.unit,
                        series: [
                          {
                            deviceId,
                            metric: variable.metricToken,
                            variableId: variable.variableId,
                            dataSourceId: variable.dataSourceId,
                          },
                        ],
                      }
                    : { metric: undefined, series: [] },
                );
              }}
            >
              <option value="">{t("features.useARegisteredMetric")}</option>
              {variableOptions.map((item) => (
                <option
                  key={item.variableId + item.dataSourceId}
                  value={item.variableId + ":" + item.dataSourceId}
                >
                  {item.label} · {item.sourceId} · {item.unit}
                </option>
              ))}
            </select>
            {variableError ? <small>{variableError}</small> : null}
          </label>
        ) : null}
        {manifest.resultType === "NOTE" ? (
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
        {positionWidget && !manifest.capabilities?.valueTypes.includes("coordinates") ? (
          <VehicleFieldSelection
            deviceId={deviceId}
            sourceId={String(draft.query.sourceId ?? "")}
            value={String(draft.presentation.vehicleField ?? "")}
            allowedTypes={fieldTypes}
            widgetType={widget.type}
            visualization={
              widget.type === "vehicle-timeline"
                ? String(draft.presentation.visualization ?? "list")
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
          <div className="dashboard-comparison-series">
            {(draft.binding.deviceIds ?? []).slice(1).map((id, index) => (
              <div key={index}>
                <EntitySelector
                  label={t("features.selectedEquipmentValue", { value0: index + 2 })}
                  options={[]}
                  loadOptions={loadDevices}
                  value={id}
                  onChange={(value) =>
                    setDraft({
                      ...draft,
                      binding: {
                        ...draft.binding,
                        deviceIds: (draft.binding.deviceIds ?? []).map((prior, i) =>
                          i === index + 1 ? value : prior,
                        ),
                      },
                    })
                  }
                />
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() =>
                    setDraft({
                      ...draft,
                      binding: {
                        ...draft.binding,
                        deviceIds: (draft.binding.deviceIds ?? []).filter(
                          (_, i) => i !== index + 1,
                        ),
                      },
                    })
                  }
                >
                  <Trans i18nKey="features.removeEquipment2" values={{ value0: index + 2 }} />
                </button>
              </div>
            ))}
            <button
              type="button"
              className="ghost-button"
              disabled={
                !deviceId ||
                (draft.binding.deviceIds?.length ?? 0) >= 50 ||
                draft.binding.deviceIds?.includes("")
              }
              onClick={() =>
                setDraft({
                  ...draft,
                  binding: {
                    ...draft.binding,
                    deviceIds: [...(draft.binding.deviceIds ?? []), ""],
                  },
                })
              }
            >
              {t("features.addSelectedEquipment")}
            </button>
          </div>
        ) : null}
        {manifest.resultType === "SERIES" && !selectedVariable ? (
          <div className="dashboard-comparison-series">
            <small>{t("features.compareTheSameRecordedMetricAcrossEquipmentOnOneColored")}</small>
            {comparisonSeries.map((series, index) => (
              <div key={index}>
                <EntitySelector
                  label={t("features.comparisonEquipmentValue", { value0: index + 1 })}
                  options={[]}
                  loadOptions={loadDevices}
                  value={series.deviceId}
                  onChange={(id) =>
                    query({
                      series: [
                        { deviceId, metric: String(draft.query.metric ?? "") },
                        ...comparisonSeries.map((s, i) =>
                          i === index ? { ...s, deviceId: id } : s,
                        ),
                      ],
                    })
                  }
                />
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() =>
                    query({
                      series: [
                        { deviceId, metric: String(draft.query.metric ?? "") },
                        ...comparisonSeries.filter((_, i) => i !== index),
                      ],
                    })
                  }
                >
                  <Trans i18nKey="features.removeComparison2" values={{ value0: index + 1 }} />
                </button>
              </div>
            ))}
            <button
              type="button"
              className="ghost-button"
              disabled={comparisonSeries.length >= 7 || !selected}
              onClick={() =>
                query({
                  series: [
                    { deviceId, metric: String(draft.query.metric ?? "") },
                    ...comparisonSeries,
                    { deviceId: "", metric: String(draft.query.metric ?? "") },
                  ],
                })
              }
            >
              {t("features.addComparisonEquipment")}
            </button>
          </div>
        ) : null}
        {manifest.resultType === "COST" ? (
          <EnergyTariffSetup
            accountId={draft.binding.accountId}
            workspaceId={draft.binding.workspaceId}
          />
        ) : null}
        {manifest.resultType === "OPERATIONS" && deviceId ? (
          <OperationalFactsSetup
            key={deviceId}
            deviceId={deviceId}
            accountId={draft.binding.accountId}
            workspaceId={draft.binding.workspaceId}
          />
        ) : null}
        {["COST", "OPERATIONS"].includes(manifest.resultType) ? (
          <label>
            <input
              type="checkbox"
              checked={draft.query.independentMetersConfirmed === true}
              onChange={(event) => query({ independentMetersConfirmed: event.target.checked })}
            />{" "}
            {t("features.iReviewedTheIndependentMeterBoundaryForTheseEnergyCalculations")}
          </label>
        ) : null}
        {["ENERGY", "ENERGY_RANKING"].includes(manifest.resultType) ? (
          <>
            <label>
              <input
                type="checkbox"
                checked={draft.query.independentMetersConfirmed === true}
                onChange={(event) => query({ independentMetersConfirmed: event.target.checked })}
              />{" "}
              {t("features.iReviewedThisScopeAndSelectedIndependentPhysicalMeters")}
            </label>
            <p>{t("features.useOneUpstreamMeterOrItsIndependentChildrenDuplicateIdentities")}</p>
            {deviceId ? (
              <EnergyMeterSetup key={deviceId} deviceId={deviceId} />
            ) : (
              <p>{t("features.selectEquipmentToSetUpItsPhysicalMeterReviewEvery")}</p>
            )}
          </>
        ) : null}
      </fieldset>
      <fieldset hidden={section !== "Calculation"}>
        <WidgetCalculationSettings draft={draft} manifest={manifest} query={query} />
      </fieldset>
      <fieldset hidden={section !== "Appearance"}>
        <legend>{t("features.appearance")}</legend>
        <WidgetAppearanceSettings widget={draft} manifest={manifest} onChange={setDraft} />
      </fieldset>
      <fieldset hidden={section !== "Navigation"}>
        <legend>{t("features.drillDown")}</legend>
        <label>
          {t("features.destination")}{" "}
          <select
            value={draft.navigation.href ?? ""}
            onChange={(event) =>
              setDraft({
                ...draft,
                navigation: event.target.value ? { href: event.target.value } : {},
              })
            }
          >
            <option value="">{t("features.none")}</option>
            <option value="/devices">{t("app.devices2")}</option>
            <option value="/alerts">{t("app.alerts2")}</option>
            <option value="/maintenance">{t("app.maintenance2")}</option>
            <option value="/settings/ml">{t("app.mlWorkspace")}</option>
            {deviceId ? (
              <option value={`/devices/${deviceId}`}>{t("features.boundDevice")}</option>
            ) : null}
          </select>
        </label>
      </fieldset>
      {layoutControls ? <div hidden={section !== "Layout"}>{layoutControls}</div> : null}
      <div className="action-row" hidden={section === "Layout"}>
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
