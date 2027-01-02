import { codeLabel } from "../../shared/codeLabel";
import { ConnectorSetup } from "./ConnectorSetup";
import { connectorSchema, sourceKindSchema, sourceProtocolSchema } from "../sourceConnection";
import { DataSourceProtocol, DataSourceType } from "../deviceContract";
import { useTranslation } from "react-i18next";
import { TelemetryTemplatePanel } from "./TelemetryTemplatePanel";
import { Link } from "react-router-dom";
import { activationRoute } from "../DeviceActivationSummary";
import { CsvImportPreview, inspectImportCsv } from "../CsvImportPreview";
import { AnalyticsConfigurationFields } from "../AnalyticsConfigurationFields";
import { SourceMappingLauncher } from "./SourceMappingLauncher";

import { useDeviceRegistryActions } from "./useDeviceRegistryActions";
import { DEFAULT_METRIC_DEFINITIONS } from "../../features/telemetry/model/telemetry.constants";
const sourceTypes = [
  DataSourceType.SMART_PLUG,
  DataSourceType.SENSOR,
  DataSourceType.SIMULATOR,
  DataSourceType.MQTT,
  DataSourceType.API,
  DataSourceType.CSV,
  DataSourceType.CUSTOM,
];
const sourceProtocols = [
  DataSourceProtocol.REST,
  DataSourceProtocol.MQTT,
  DataSourceProtocol.CSV,
  DataSourceProtocol.WEBHOOK,
  DataSourceProtocol.VENDOR_API,
  DataSourceProtocol.HTTP_POLLING,
  DataSourceProtocol.MODBUS_TCP,
  DataSourceProtocol.OPC_UA,
];

export function DeviceConfigurationPanel({
  registry,
  sourceToken,
}: {
  registry: ReturnType<typeof useDeviceRegistryActions>;
  sourceToken: string | null;
}) {
  const { t } = useTranslation();
  const {
    dataSources,
    sensors,
    analyticsConfig,
    setAnalyticsConfig,
    analyticsConfigText,
    setAnalyticsConfigText,
    dataSourceExternalId,
    setDataSourceExternalId,
    dataSourceType,
    setDataSourceType,
    dataSourceProtocol,
    setDataSourceProtocol,
    sourceCsvText,
    setSourceCsvText,
    sourceCsvMessage,
    sensorName,
    setSensorName,
    sensorType,
    setSensorType,
    sensorUnit,
    setSensorUnit,
    sensorMetricMapping,
    setSensorMetricMapping,
    sensorMetadataText,
    setSensorMetadataText,
    isRegistryBusy,
    loadRegistry,
    addDataSource,
    rotateSourceToken,
    revokeSourceToken,
    disableSource,
    importSourcesCsv,
    exportSourcesCsv,
    addSensor,
    removeSensor,
    saveAnalyticsConfig,
  } = registry;
  const selected = connectorSchema.safeParse(dataSourceProtocol);
  const lastSourceToken = registry.lastSourceToken ?? sourceToken;
  return (
    <section className="registry-grid">
      {registry.confirmationDialog}
      <TelemetryTemplatePanel sources={dataSources} onAssigned={() => loadRegistry()} />
      {dataSources[0] ? (
        <section className="panel">
          <h2>{t("devices.deviceVariables")}</h2>
          <p>{t("devices.calculateAndStoreValuesFromRetainedSourceFieldsThenUse")}</p>
          <Link
            className="ghost-button button-link"
            to={`/devices/${dataSources[0].deviceId}/variables`}
          >
            {t("devices.configureVariablesForThisDeviceType")}
          </Link>
        </section>
      ) : null}
      <section className="panel">
        <div className="section-header">
          <div>
            <h2>{t("devices.dataSources")}</h2>
            <p>{t("devices.manageIngestionIdentitiesAndSourceCredentials")}</p>
          </div>
          <button className="ghost-button" type="button" onClick={() => void exportSourcesCsv()}>
            {t("devices.exportCsv")}
          </button>
        </div>
        {lastSourceToken ? (
          <div className="success-message">
            {t("devices.newSourceToken")} <code>{lastSourceToken}</code>
          </div>
        ) : null}
        <div className="form-stack registry-form">
          <div className="form-grid-three">
            <label>
              {t("devices.externalId")}{" "}
              <input
                value={dataSourceExternalId}
                onChange={(event) => setDataSourceExternalId(event.target.value)}
                placeholder={t("devices.plug001")}
              />
            </label>
            <label>
              {t("devices.sourceType")}{" "}
              <select
                value={dataSourceType}
                onChange={(event) => setDataSourceType(sourceKindSchema.parse(event.target.value))}
              >
                {sourceTypes.map((value) => (
                  <option value={value} key={value}>
                    {codeLabel(value)}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("devices.protocol")}{" "}
              <select
                value={dataSourceProtocol}
                onChange={(event) =>
                  setDataSourceProtocol(sourceProtocolSchema.parse(event.target.value))
                }
              >
                {sourceProtocols.map((value) => (
                  <option value={value} key={value}>
                    {codeLabel(value)}
                  </option>
                ))}
              </select>
            </label>
          </div>
          {selected.success ? (
            <ConnectorSetup
              key={selected.data}
              protocol={selected.data}
              busy={isRegistryBusy || !dataSourceExternalId.trim()}
              save={addDataSource}
            />
          ) : (
            <button
              className="primary-button"
              type="button"
              onClick={() => void addDataSource()}
              disabled={isRegistryBusy || !dataSourceExternalId.trim()}
            >
              {t("devices.addSource")}
            </button>
          )}
        </div>
        <div className="registry-list">
          {dataSources.map((source) => (
            <article className="registry-row" key={source.id}>
              <div>
                <strong>{source.externalId}</strong>
                <span>
                  {codeLabel(source.sourceType)} - {codeLabel(source.protocol)}
                </span>
                {connectorSchema.safeParse(source.protocol).success && (
                  <ConnectorSetup
                    key={source.configVersion}
                    protocol={connectorSchema.parse(source.protocol)}
                    source={source}
                    busy={isRegistryBusy}
                    save={(profile) => registry.completeSource(source, profile)}
                  />
                )}
              </div>
              <div className="action-row">
                <Link
                  className="ghost-button button-link"
                  to={activationRoute(source.deviceId, source.id)}
                >
                  {t("devices.openActivation")}
                </Link>
                <SourceMappingLauncher sourceId={source.id} deviceId={source.deviceId} />
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => void rotateSourceToken(source.id)}
                  disabled={isRegistryBusy}
                >
                  {t("devices.rotateToken")}
                </button>
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => void revokeSourceToken(source.id)}
                  disabled={isRegistryBusy}
                >
                  {t("devices.revoke")}
                </button>
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => void disableSource(source.id)}
                  disabled={isRegistryBusy}
                >
                  {t("devices.disable")}
                </button>
              </div>
            </article>
          ))}
          {registry.registryLoaded && dataSources.length === 0 ? (
            <div className="empty-state">{t("devices.noDataSourcesConfigured")}</div>
          ) : null}
        </div>
        <details className="advanced-yaml">
          <summary>{t("devices.importDataSourcesCsv")}</summary>
          <div className="form-stack">
            <p className="muted-text">{t("devices.headerExternalidSourcetypeProtocol")}</p>
            <CsvImportPreview
              text={sourceCsvText}
              onChange={setSourceCsvText}
              columns={["externalId", "sourceType", "protocol"]}
              example="meter-001,SMART_PLUG,REST"
              busy={isRegistryBusy}
            />
            {sourceCsvMessage ? (
              <div className="status-note" role="status">
                {sourceCsvMessage}
              </div>
            ) : null}
            <button
              className="primary-button"
              type="button"
              onClick={() => void importSourcesCsv()}
              disabled={
                isRegistryBusy ||
                !inspectImportCsv(sourceCsvText, ["externalId", "sourceType", "protocol"]).valid
              }
            >
              {t("devices.importSources")}
            </button>
          </div>
        </details>
      </section>

      <section className="panel">
        <div className="section-header">
          <div>
            <h2>{t("devices.sensors")}</h2>
            <p>{t("devices.mapPhysicalSensorsToTelemetryMetrics")}</p>
          </div>
        </div>
        <div className="form-stack registry-form">
          <div className="form-grid-two">
            <label>
              {t("design.name")}{" "}
              <input
                value={sensorName}
                onChange={(event) => setSensorName(event.target.value)}
                placeholder={t("devices.mainPowerClamp")}
              />
            </label>
            <label>
              {t("devices.type")}{" "}
              <input
                value={sensorType}
                onChange={(event) => setSensorType(event.target.value)}
                placeholder={t("devices.power")}
              />
            </label>
            <label>
              {t("devices.unit")}{" "}
              <input
                value={sensorUnit}
                onChange={(event) => setSensorUnit(event.target.value)}
                placeholder={t("devices.w")}
              />
            </label>
            <label>
              {t("devices.metricMapping")}{" "}
              <input
                list="sensor-metric-options"
                value={sensorMetricMapping}
                onChange={(event) => {
                  setSensorMetricMapping(event.target.value);
                  const metric = DEFAULT_METRIC_DEFINITIONS.find(
                    (item) => item.key === event.target.value,
                  );
                  if (metric) setSensorUnit(metric.unit);
                }}
                placeholder={t("devices.activepowerw")}
              />
              <datalist id="sensor-metric-options">
                {DEFAULT_METRIC_DEFINITIONS.map((metric) => (
                  <option key={metric.key} value={metric.key}>
                    {metric.name} · {metric.unit}
                  </option>
                ))}
              </datalist>
              <small>{t("devices.choosingAKnownMetricFillsItsUnitCustomMappingsRemain")}</small>
            </label>
          </div>
          <details>
            <summary>{t("devices.advancedSensorMetadata")}</summary>
            <label>
              {t("devices.metadataJson")}{" "}
              <textarea
                className="small-textarea"
                value={sensorMetadataText}
                onChange={(event) => setSensorMetadataText(event.target.value)}
              />
            </label>
          </details>
          <button
            className="primary-button"
            type="button"
            onClick={() => void addSensor()}
            disabled={isRegistryBusy || !sensorName.trim() || !sensorType.trim()}
          >
            {t("devices.addSensor")}
          </button>
        </div>
        <div className="registry-list">
          {sensors.map((sensor) => (
            <article className="registry-row" key={sensor.id}>
              <div>
                <strong>{sensor.name}</strong>
                <span>
                  {codeLabel(sensor.type)} - {sensor.metricMapping ?? t("devices.noMetric")}{" "}
                  {sensor.unit ? `(${sensor.unit})` : ""}
                </span>
              </div>
              <button
                className="ghost-button"
                type="button"
                onClick={() => void removeSensor(sensor.id)}
                disabled={isRegistryBusy}
              >
                {t("devices.delete")}
              </button>
            </article>
          ))}
          {registry.registryLoaded && sensors.length === 0 ? (
            <div className="empty-state">{t("devices.noSensorsConfigured")}</div>
          ) : null}
        </div>
      </section>

      <section className="panel">
        <div className="section-header">
          <div>
            <h2>{t("devices.analyticsConfig")}</h2>
            <p>{t("devices.deviceSpecificAnalyticsSettings")}</p>
          </div>
          <label className="inline-toggle">
            <input
              type="checkbox"
              checked={analyticsConfig?.enabled ?? false}
              disabled={!analyticsConfig}
              onChange={(event) =>
                setAnalyticsConfig((current) => ({
                  enabled: event.target.checked,
                  config: current?.config ?? {},
                }))
              }
            />{" "}
            {t("devices.enabled")}
          </label>
        </div>
        <AnalyticsConfigurationFields
          text={analyticsConfigText}
          onChange={setAnalyticsConfigText}
        />
        <div className="action-row action-row-start">
          <button
            className="primary-button"
            type="button"
            onClick={() => void saveAnalyticsConfig()}
            disabled={isRegistryBusy || !analyticsConfig}
          >
            {t("devices.saveAnalyticsConfig")}
          </button>
        </div>
      </section>
    </section>
  );
}
