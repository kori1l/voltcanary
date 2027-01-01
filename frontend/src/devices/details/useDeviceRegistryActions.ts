import { DataSourceProtocol, DataSourceType } from "../deviceContract";
import { useTranslation } from "react-i18next";
import { useState } from "react";
import {
  AnalyticsConfig,
  createDataSource,
  updateDataSource,
  type SourceProfile,
  createDataSourceToken,
  createSensor,
  DataSource,
  deleteSensor,
  disableDataSource,
  exportDataSourcesCsv,
  getAnalyticsConfig,
  importDataSourcesCsv,
  listDataSources,
  listSensors,
  revokeDataSourceToken,
  Sensor,
  updateAnalyticsConfig,
} from "../devicesApi";
import { downloadText, parseJsonObject } from "./deviceDetailsFormatting";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { inspectImportCsv } from "../CsvImportPreview";

export function useDeviceRegistryActions({
  deviceId,
  onSourceTokenRotated,
}: {
  deviceId: string | undefined;
  onSourceTokenRotated: (dataSourceId: string, token: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [dataSources, setDataSources] = useState<DataSource[]>([]);
  const [sensors, setSensors] = useState<Sensor[]>([]);
  const [analyticsConfig, setAnalyticsConfig] = useState<AnalyticsConfig | null>(null);
  const [analyticsConfigText, setAnalyticsConfigText] = useState(
    '{\n  "baselineWindowDays": 14\n}',
  );
  const [dataSourceExternalId, setDataSourceExternalId] = useState("");
  const [dataSourceType, setDataSourceType] = useState<DataSourceType>(DataSourceType.SMART_PLUG);
  const [dataSourceProtocol, setDataSourceProtocol] = useState<DataSourceProtocol>(
    DataSourceProtocol.REST,
  );
  const [sourceCsvText, setSourceCsvText] = useState("externalId,sourceType,protocol\n");
  const [sourceCsvMessage, setSourceCsvMessage] = useState<string | null>(null);
  const [lastSourceToken, setLastSourceToken] = useState<string | null>(null);
  const [sensorName, setSensorName] = useState("");
  const [sensorType, setSensorType] = useState("");
  const [sensorUnit, setSensorUnit] = useState("");
  const [sensorMetricMapping, setSensorMetricMapping] = useState("");
  const [sensorMetadataText, setSensorMetadataText] = useState("{}");
  const [isRegistryBusy, setIsRegistryBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const confirmation = useActionConfirmation();
  const [registryLoaded, setRegistryLoaded] = useState(false);

  async function loadRegistry(currentDeviceId = deviceId) {
    if (!currentDeviceId) {
      return;
    }
    const [sourcesResponse, sensorsResponse, analyticsConfigResponse] = await Promise.allSettled([
      listDataSources(currentDeviceId),
      listSensors(currentDeviceId),
      getAnalyticsConfig(currentDeviceId),
    ]);
    if (sourcesResponse.status === "fulfilled") setDataSources(sourcesResponse.value);
    if (sensorsResponse.status === "fulfilled") setSensors(sensorsResponse.value);
    if (analyticsConfigResponse.status === "fulfilled") {
      setAnalyticsConfig(analyticsConfigResponse.value);
      setAnalyticsConfigText(JSON.stringify(analyticsConfigResponse.value.config ?? {}, null, 2));
    }
    const failures = [sourcesResponse, sensorsResponse, analyticsConfigResponse].flatMap(
      (result, index) =>
        result.status === "rejected"
          ? [
              [t("devices.sources2"), t("devices.sensors"), t("devices.analyticsConfiguration")][
                index
              ],
            ]
          : [],
    );
    setRegistryLoaded(failures.length === 0);
    if (failures.length)
      setError(
        t("devices.valueUnavailableRetainedRecordsMayBeStale", { value0: failures.join(", ") }),
      );
  }

  async function addDataSource(profile: SourceProfile = {}) {
    if (!deviceId) return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      await createDataSource(deviceId, {
        externalId: dataSourceExternalId,
        sourceType: dataSourceType,
        protocol: dataSourceProtocol,
        ...profile,
      });
      setDataSourceExternalId("");
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToCreateDataSource"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function completeSource(source: DataSource, profile: SourceProfile) {
    if (!deviceId || source.deviceId !== deviceId) return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      if (!source.configVersion) throw new Error(t("devices.sourceConfirmationIsIncomplete"));
      const updated = await updateDataSource(
        deviceId,
        source.id,
        {
          sourceType: source.sourceType,
          protocol: source.protocol,
          externalId: source.externalId,
          ...profile,
        },
        source.configVersion,
      );
      if (updated.deviceId !== deviceId || updated.id !== source.id || !updated.configVersion)
        throw new Error(t("devices.sourceConfirmationIsIncomplete"));
      setDataSources((current) => current.map((item) => (item.id === source.id ? updated : item)));
    } catch {
      setError(t("devices.invalidProfile"));
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function rotateSourceToken(dataSourceId: string) {
    if (!deviceId) return;
    if (
      (await confirmation.confirm({
        title: t("devices.rotateSourceToken"),
        object:
          dataSources.find((source) => source.id === dataSourceId)?.externalId ?? dataSourceId,
        impact: t("devices.replacesTheActiveCredentialExternalIntegrationsUsingThePrevious"),
        dependencies: t("devices.theAttachedSimulatorConfigurationIsUpdatedWithTheNew"),
      })) === null
    )
      return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      const response = await createDataSourceToken(deviceId, dataSourceId);
      setLastSourceToken(response.token);
      await onSourceTokenRotated(dataSourceId, response.token);
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToRotateSourceToken"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function revokeSourceToken(dataSourceId: string) {
    if (!deviceId) return;
    if (
      (await confirmation.confirm({
        title: t("devices.revokeSourceToken"),
        object:
          dataSources.find((source) => source.id === dataSourceId)?.externalId ?? dataSourceId,
        impact: t("devices.invalidatesTheActiveCredentialSendersUsingItCanNo"),
      })) === null
    )
      return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      await revokeDataSourceToken(deviceId, dataSourceId);
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToRevokeSourceToken"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function disableSource(dataSourceId: string) {
    if (!deviceId) return;
    if (
      (await confirmation.confirm({
        title: t("devices.disableSource"),
        object:
          dataSources.find((source) => source.id === dataSourceId)?.externalId ?? dataSourceId,
        impact: t("devices.disablesIngestionFromThisSourceTelemetryGapsCanAffect"),
      })) === null
    )
      return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      await disableDataSource(deviceId, dataSourceId);
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToDisableDataSource"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function importSourcesCsv() {
    if (!deviceId) return;
    if (
      !inspectImportCsv(sourceCsvText, ["externalId", "sourceType", "protocol"]).valid ||
      isRegistryBusy
    )
      return;
    setIsRegistryBusy(true);
    setSourceCsvMessage(null);
    setError(null);
    try {
      const response = await importDataSourcesCsv(deviceId, sourceCsvText);
      setSourceCsvMessage(
        response.errors.length > 0
          ? t("devices.importedValueValue", {
              value0: response.importedCount,
              value1: response.errors.join("; "),
            })
          : t("devices.importedValueDataSources", { value0: response.importedCount }),
      );
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToImportDataSources"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function exportSourcesCsv() {
    if (!deviceId) return;
    setError(null);
    try {
      downloadText(
        await exportDataSourcesCsv(deviceId),
        `device-${deviceId}-sources.csv`,
        "text/csv",
      );
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToExportDataSources"),
      );
    }
  }

  async function addSensor() {
    if (!deviceId) return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      await createSensor(deviceId, {
        name: sensorName,
        type: sensorType,
        unit: sensorUnit || null,
        metricMapping: sensorMetricMapping || null,
        metadata: parseJsonObject(sensorMetadataText),
      });
      setSensorName("");
      setSensorType("");
      setSensorUnit("");
      setSensorMetricMapping("");
      setSensorMetadataText("{}");
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("devices.failedToCreateSensor"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function removeSensor(sensorId: string) {
    if (!deviceId) return;
    if (
      (await confirmation.confirm({
        title: t("devices.deleteSensor"),
        object: sensors.find((sensor) => sensor.id === sensorId)?.name ?? sensorId,
        impact: t("devices.removesThisPhysicalSensorMappingExistingTelemetryHistoryIs"),
      })) === null
    )
      return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      await deleteSensor(deviceId, sensorId);
      await loadRegistry(deviceId);
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("devices.failedToDeleteSensor"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  async function saveAnalyticsConfig() {
    if (!deviceId || !analyticsConfig) return;
    setIsRegistryBusy(true);
    setError(null);
    try {
      const config = parseJsonObject(analyticsConfigText) ?? {};
      if (
        config.baselineWindowDays !== undefined &&
        (!Number.isInteger(config.baselineWindowDays) || Number(config.baselineWindowDays) < 1)
      )
        throw new Error(t("devices.baselineWindowDaysMustBeAPositiveInteger"));
      const saved = await updateAnalyticsConfig(deviceId, {
        enabled: analyticsConfig.enabled,
        config,
      });
      setAnalyticsConfig(saved);
      setAnalyticsConfigText(JSON.stringify(saved.config ?? {}, null, 2));
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("devices.failedToSaveAnalyticsConfig"),
      );
    } finally {
      setIsRegistryBusy(false);
    }
  }

  return {
    confirmationDialog: confirmation.dialog,
    registryLoaded,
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
    lastSourceToken,
    setLastSourceToken,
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
    error,
    setError,
    loadRegistry,
    addDataSource,
    completeSource,
    rotateSourceToken,
    revokeSourceToken,
    disableSource,
    importSourcesCsv,
    exportSourcesCsv,
    addSensor,
    removeSensor,
    saveAnalyticsConfig,
  };
}
