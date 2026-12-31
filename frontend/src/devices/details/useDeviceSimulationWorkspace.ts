import { DataSourceType, DataSourceProtocol } from "../deviceContract";
import {
  SimulationProfile,
  defaultSimulationPreset,
  SimulationProtocol,
} from "../../simulation/simulationContract";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";
import {
  SimulationRunStatus,
  getSimulationConfig,
  getSimulationRuns,
  getSimulationStatus,
  getSimulationTemplate,
  resetSimulationTemplate,
  saveSimulationConfig,
  SimulationConfig,
  SimulationRun,
  startSimulation,
  stopSimulation,
  validateSimulationConfig,
} from "../../simulation/simulationApi";
import { t } from "../../i18n";
import { useTranslation } from "react-i18next";
import { useEffect, useMemo, useState, useEffectEvent } from "react";
import type { PageResponse } from "../../api/page";
import {
  readDeviceSourcePreference,
  writeDeviceSourcePreference,
} from "../deviceSourcePreferences";
import { createDataSourceToken, updateDataSource } from "../devicesApi";
import { useDeviceSimulationPresets } from "../useDeviceSimulationPresets";
import { DeviceDetailsTab } from "./DeviceTabs";
import { readSimulationSettings, SimulationSettings, updateSimulationYaml } from "./simulationYaml";
import { useActionConfirmation } from "../../components/useActionConfirmation";
import { useSectionResource } from "../../components/useSectionResource";
import { useSimulationDraft } from "./useSimulationDraft";

const SIMULATION_POLL_INTERVAL_MS = 5000;
const SIMULATION_SETTINGS_DEBOUNCE_MS = 350;

interface SimulationRuntime {
  status: SimulationRun;
}

function validationMessage(result: Awaited<ReturnType<typeof validateSimulationConfig>>) {
  return result.valid
    ? t("devices.yamlIsValid")
    : result.errors.map((item) => `${item.path}: ${item.message}`).join("; ");
}

export function useDeviceSimulationWorkspace({
  deviceId,
  activeTab,
  onSourceTokenGenerated,
}: {
  deviceId: string | undefined;
  activeTab: DeviceDetailsTab;
  onSourceTokenGenerated: (token: string) => void;
}) {
  const { t } = useTranslation();
  const config = useSectionResource<SimulationConfig>(deviceId);
  const runtime = useSectionResource<SimulationRuntime>(deviceId);
  const [historySelection, setHistorySelection] = useState({ deviceId, page: 0 });
  const historyPage = historySelection.deviceId === deviceId ? historySelection.page : 0;
  const history = useSectionResource<PageResponse<SimulationRun>>(`${deviceId}:${historyPage}`);
  const templates = useSectionResource<{ yamlConfig: string }>(deviceId);
  const validation =
    useSectionResource<Awaited<ReturnType<typeof validateSimulationConfig>>>(deviceId);
  const draft = useSimulationDraft(deviceId);
  const { yaml, profile, protocol, preset, message } = draft.value;
  const simulationConfig = config.data;
  const simulationStatus = runtime.data?.status ?? null;
  const presetResource = useDeviceSimulationPresets(activeTab === "simulation");
  const simulationPresets = (presetResource.data ?? []).filter((item) =>
    item.compatibleProfiles
      ? item.compatibleProfiles.includes(profile)
      : profile !== SimulationProfile.VEHICLE_GPS,
  );
  const confirmation = useActionConfirmation();
  const simulationSettings = useMemo(() => readSimulationSettings(yaml), [yaml]);
  const simulationSourceId =
    simulationSettings.sourceId || readDeviceSourcePreference(deviceId) || "plug-001";
  const hasUnsavedSimulation = Boolean(
    simulationConfig &&
    (yaml !== simulationConfig.yamlConfig ||
      profile !== simulationConfig.profile ||
      protocol !== simulationConfig.protocol),
  );

  function setSimulationYaml(value: string | ((previous: string) => string)) {
    draft.edit((previous) => ({
      ...previous,
      yaml: typeof value === "function" ? value(previous.yaml) : value,
      validation: {
        valid: false,
        message: t("devices.draftChangedValidatingYaml"),
      },
    }));
  }

  async function loadSimulation(currentDeviceId = deviceId) {
    if (!currentDeviceId || currentDeviceId !== deviceId) return;
    const current = draft.unchanged();
    const inScope = draft.ticket();
    const loaded = await config.load(() => getSimulationConfig(currentDeviceId));
    if (loaded && current())
      draft.edit({
        yaml: loaded.yamlConfig,
        profile: loaded.profile,
        protocol: loaded.protocol,
        preset: defaultSimulationPreset(loaded.profile),
      });
    if (inScope()) await refreshSimulationRuntime(currentDeviceId);
  }

  async function refreshSimulationRuntime(currentDeviceId = deviceId) {
    if (!currentDeviceId || currentDeviceId !== deviceId) return;
    await Promise.all([
      runtime.load(async () => ({ status: await getSimulationStatus(currentDeviceId) })),
      history.load(() => getSimulationRuns(currentDeviceId, historyPage)),
    ]);
  }

  const pollRuntime = useEffectEvent(refreshSimulationRuntime);
  const loadOrRefresh = useEffectEvent(() => {
    if (simulationConfig) void refreshSimulationRuntime();
    else void loadSimulation();
  });
  useTriggeredEffect([config.load, historyPage], [deviceId, activeTab], () => {
    if (deviceId && activeTab === "simulation") loadOrRefresh();
  });

  const runStatus = simulationStatus?.status;
  useTriggeredEffect([runtime.load, historyPage], [deviceId, runStatus], () => {
    if (!deviceId || runStatus !== SimulationRunStatus.RUNNING) return;
    const interval = window.setInterval(() => void pollRuntime(), SIMULATION_POLL_INTERVAL_MS);
    return () => window.clearInterval(interval);
  });

  const captureDraft = useEffectEvent(() => draft.unchanged());
  const publishValidation = useEffectEvent(
    (result: Awaited<ReturnType<typeof validateSimulationConfig>>) =>
      draft.update({ validation: { valid: result.valid, message: validationMessage(result) } }),
  );
  const configId = simulationConfig?.id;
  useEffect(() => {
    if (!deviceId || !configId || !yaml) return;
    const current = captureDraft();
    const timer = window.setTimeout(async () => {
      const result = await validation.load(() => validateSimulationConfig(deviceId, yaml));
      if (result && current()) publishValidation(result);
    }, SIMULATION_SETTINGS_DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
  }, [deviceId, configId, yaml, validation.load]);

  async function validateYaml() {
    if (!deviceId) return;
    const unchanged = draft.unchanged();
    draft.update({ validation: { valid: false, message: t("devices.validatingYaml") } });
    await draft.run(t("devices.yamlValidation"), async (current) => {
      const result = await validateSimulationConfig(deviceId, yaml);
      if (current() && unchanged())
        draft.update({
          validation: {
            valid: result.valid,
            message: validationMessage(result),
          },
          message: validationMessage(result),
        });
    });
  }

  async function saveCurrentSimulationConfig(rotateToken: boolean, current: () => boolean) {
    if (!deviceId || !simulationConfig) throw new Error(t("devices.simulationConfigIsNotLoaded"));
    const yamlConfig = updateSimulationYaml(
      yaml.replace(/protocol:\s*(HTTP|MQTT)/, `protocol: ${protocol}`),
      "sourceId",
      simulationSourceId,
    );
    await updateDataSource(deviceId, simulationConfig.dataSourceId, {
      sourceType: DataSourceType.SIMULATOR,
      protocol:
        protocol === SimulationProtocol.MQTT ? SimulationProtocol.MQTT : DataSourceProtocol.REST,
      externalId: simulationSourceId,
    });
    if (!current()) return null;
    const token = rotateToken
      ? await createDataSourceToken(deviceId, simulationConfig.dataSourceId)
      : null;
    if (!current()) return null;
    if (token) onSourceTokenGenerated(token.token);
    writeDeviceSourcePreference(deviceId, simulationSourceId);
    return saveSimulationConfig(deviceId, {
      dataSourceId: simulationConfig.dataSourceId,
      name: simulationConfig.name,
      profile,
      protocol,
      yamlConfig,
      ...(token ? { sourceToken: token.token } : {}),
    });
  }

  async function saveYaml() {
    if (!deviceId || !simulationConfig) return;
    const unchanged = draft.unchanged();
    await draft.run(t("devices.saveConfiguration"), async (current) => {
      const saved = await saveCurrentSimulationConfig(false, current);
      if (!saved || !current()) return;
      config.setData(saved);
      if (unchanged())
        draft.edit({
          yaml: saved.yamlConfig,
          profile: saved.profile,
          protocol: saved.protocol,
        });
      draft.update({ message: t("devices.configSaved") });
    });
  }

  function updateSimulationField(field: keyof SimulationSettings, value: string | boolean) {
    setSimulationYaml((previous) => updateSimulationYaml(previous, field, value));
  }

  async function loadTemplate(loader: () => Promise<{ yamlConfig: string }>, success: string) {
    const current = draft.unchanged();
    const template = await templates.load(loader);
    if (template && current())
      draft.edit({
        yaml: template.yamlConfig,
        message: success,
        validation: {
          valid: false,
          message: t("devices.draftChangedValidatingYaml"),
        },
      });
  }

  function changeSimulationProfile(nextProfile: string) {
    const nextPreset = defaultSimulationPreset(nextProfile);
    draft.edit({
      profile: nextProfile,
      preset: nextPreset,
      validation: { valid: false, message: t("devices.loadingProfileTemplate") },
    });
    void loadTemplate(
      () => getSimulationTemplate(nextProfile, simulationSourceId, nextPreset),
      t("devices.profileTemplateLoadedAsAnUnsavedDraftSaveTo"),
    );
  }

  function changeSimulationProtocol(nextProtocol: string) {
    draft.edit((previous) => ({
      ...previous,
      protocol: nextProtocol,
      yaml: updateSimulationYaml(previous.yaml, "protocol", nextProtocol),
      validation: {
        valid: false,
        message: t("devices.draftChangedValidatingYaml"),
      },
    }));
  }

  async function toggleSimulation() {
    if (!deviceId || !simulationConfig) return;
    const unchanged = draft.unchanged();
    await draft.run(t("devices.simulationAction"), async (current) => {
      if (simulationStatus?.status !== SimulationRunStatus.RUNNING) {
        const confirmed = await confirmation.confirm({
          title: t("devices.startSimulator"),
          object: simulationConfig.name,
          impact: t("devices.valueTelemetryGenerationHttpStartRotatesTheSourceCredential", {
            value0: hasUnsavedSimulation
              ? t("devices.savesTheCurrentDraftThenStarts")
              : t("devices.starts"),
          }),
        });
        if (confirmed === null || !current() || !unchanged()) return;
        const saved = await saveCurrentSimulationConfig(
          protocol === SimulationProtocol.HTTP,
          current,
        );
        if (!saved || !current()) return;
        config.setData(saved);
        await startSimulation(deviceId);
      } else await stopSimulation(deviceId);
      if (current()) await loadSimulation();
    });
  }

  async function resetYamlTemplate() {
    if (!deviceId || !simulationConfig) return;
    const unchanged = draft.unchanged();
    await draft.run(t("devices.resetTemplate2"), async (current) => {
      if (hasUnsavedSimulation) {
        const confirmed = await confirmation.confirm({
          title: t("devices.replaceSimulatorDraft"),
          object: simulationConfig.name,
          impact: t("devices.replaceUnsavedYamlWithTheServerTemplateReviewAnd"),
        });
        if (confirmed === null || !current() || !unchanged()) return;
      }
      await loadTemplate(async () => {
        const template = await resetSimulationTemplate(deviceId, profile, simulationSourceId);
        return {
          yamlConfig: template.yamlConfig.replace(
            /protocol:\s*(HTTP|MQTT)/,
            `protocol: ${protocol}`,
          ),
        };
      }, t("devices.templateLoaded"));
    });
  }

  async function applyPreset() {
    if (!deviceId || !simulationConfig) return;
    const unchanged = draft.unchanged();
    await draft.run(t("devices.loadPreset"), async (current) => {
      if (hasUnsavedSimulation) {
        const confirmed = await confirmation.confirm({
          title: t("devices.replaceSimulatorDraft"),
          object: simulationConfig.name,
          impact: t("devices.replacesUnsavedYamlWithTheSelectedPresetReviewAnd"),
        });
        if (confirmed === null || !current() || !unchanged()) return;
      }
      await loadTemplate(
        () => getSimulationTemplate(profile, simulationSourceId, preset),
        t("devices.presetLoadedAsADraftValidateAndSaveBefore"),
      );
    });
  }

  async function syncSourceToken(dataSourceId: string, token: string) {
    if (!deviceId || simulationConfig?.dataSourceId !== dataSourceId) return;
    await draft.run(
      t("devices.saveSourceCredential"),
      async (current) => {
        const latest = await getSimulationConfig(deviceId);
        if (!current() || latest.dataSourceId !== dataSourceId) return;
        const saved = await saveSimulationConfig(deviceId, {
          dataSourceId,
          name: latest.name,
          profile: latest.profile,
          protocol: latest.protocol,
          yamlConfig: latest.yamlConfig,
          sourceToken: token,
        });
        if (current()) config.setData(saved);
      },
      { waitForActive: true, propagateFailure: true },
    );
  }

  return {
    presetResource,
    hasUnsavedSimulation,
    simulationPresets,
    simulationPreset: preset,
    setSimulationPreset: (value: string) => draft.edit({ preset: value }),
    applyPreset,
    confirmationDialog: confirmation.dialog,
    simulationConfig,
    setSimulationConfig: config.setData,
    simulationStatus,
    simulationRuns: history.data?.content ?? [],
    simulationHistory: {
      page: historyPage,
      totalPages: history.data?.totalPages ?? 0,
      loading: history.refreshing,
      selectPage: (page: number) => setHistorySelection({ deviceId, page: Math.max(0, page) }),
    },
    simulationYaml: yaml,
    setSimulationYaml,
    simulationProfile: profile,
    simulationProtocol: protocol,
    simulationMessage:
      message ??
      templates.error ??
      validation.error ??
      config.error ??
      runtime.error ??
      history.error,
    simulationValidation: validation.error
      ? { valid: false, message: validation.error }
      : draft.value.validation,
    isSimulationBusy: draft.busy || templates.refreshing,
    simulationSettings,
    simulationSourceId,
    loadSimulation,
    refreshSimulationRuntime,
    validateYaml,
    saveYaml,
    updateSimulationField,
    changeSimulationProfile,
    changeSimulationProtocol,
    toggleSimulation,
    resetYamlTemplate,
    syncSourceToken,
  };
}
