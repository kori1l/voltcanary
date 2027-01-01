import { SimulationProtocol } from "../simulation/simulationContract";
import { DataSourceType, DataSourceProtocol } from "./deviceContract";
import { HttpStatus } from "../api/httpStatus";
import { t } from "../i18n";
import {
  createDataSource,
  createDataSourceToken,
  createDevice,
  CreateDeviceRequest,
  DataSource,
  Device,
} from "./devicesApi";
import {
  getSimulationTemplate,
  saveSimulationConfig,
  SimulationConfig,
  SimulationRun,
  startSimulation,
} from "../simulation/simulationApi";
import { ApiError } from "../api/client";

export const DeviceSourceMode = { API: "API", MQTT: "MQTT", SIMULATOR: "SIMULATOR" } as const;
export type DeviceSourceMode = (typeof DeviceSourceMode)[keyof typeof DeviceSourceMode];

export interface DeviceSetupResult {
  device: Device;
  dataSource: DataSource;
  simulationConfig?: SimulationConfig;
  simulationRun?: SimulationRun;
}

export interface DeviceSourceInput {
  mode: DeviceSourceMode;
  externalId: string;
}

export interface DemoDeviceInput extends DeviceSourceInput {
  profile: string;
  preset: string;
  startImmediately: boolean;
}

/** Kept in memory while the wizard is open. Never persist source credentials. */
export interface DeviceSetupProgress {
  device?: Device;
  dataSource?: DataSource;
  sourceToken?: string;
  simulationConfig?: SimulationConfig;
  simulationRun?: SimulationRun;
  unknownStage?: DeviceSetupStage;
  checkpoint?: () => void;
}
export type DeviceSetupStage =
  "location" | "device" | "source" | "credential" | "configuration" | "run";
export class UnknownDeviceSetupResult extends Error {
  constructor(public readonly stage: DeviceSetupStage) {
    super(t("devices.theValueResponseWasNotConfirmedReviewExistingRecords", { value0: stage }));
  }
}
export async function deviceSetupStep<T>(
  stage: DeviceSetupStage,
  progress: DeviceSetupProgress,
  action: () => Promise<T>,
): Promise<T> {
  if (progress.unknownStage) throw new UnknownDeviceSetupResult(progress.unknownStage);
  try {
    return await action();
  } catch (error) {
    if (
      !(error instanceof ApiError) ||
      error.status === 0 ||
      error.status >= HttpStatus.INTERNAL_SERVER_ERROR
    ) {
      progress.unknownStage = stage;
      progress.checkpoint?.();
      throw new UnknownDeviceSetupResult(stage);
    }
    throw error;
  }
}
async function registerDevice(request: CreateDeviceRequest) {
  const device = await createDevice(request);
  if (typeof device.id !== "string" || !device.id || typeof device.name !== "string")
    throw new SyntaxError(t("devices.deviceConfirmationIsIncomplete"));
  return device;
}
async function configureSource(deviceId: string, request: Parameters<typeof createDataSource>[1]) {
  const source = await createDataSource(deviceId, request);
  if (
    typeof source.id !== "string" ||
    !source.id ||
    source.deviceId !== deviceId ||
    source.externalId !== request.externalId ||
    source.protocol !== request.protocol ||
    source.sourceType !== request.sourceType
  )
    throw new SyntaxError(t("devices.sourceConfirmationIsIncomplete"));
  return source;
}

export async function createDeviceWithSource(
  deviceRequest: CreateDeviceRequest,
  source: DeviceSourceInput,
  progress: DeviceSetupProgress = {},
): Promise<DeviceSetupResult> {
  const device =
    progress.device ??
    (await deviceSetupStep("device", progress, () => registerDevice(deviceRequest)));
  progress.device = device;
  progress.checkpoint?.();
  const dataSource =
    progress.dataSource ??
    (await deviceSetupStep("source", progress, () =>
      configureSource(device.id, {
        sourceType:
          source.mode === DeviceSourceMode.MQTT ? DataSourceType.MQTT : DataSourceType.SMART_PLUG,
        protocol:
          source.mode === DeviceSourceMode.MQTT ? DataSourceProtocol.MQTT : DataSourceProtocol.REST,
        externalId: source.externalId,
      }),
    ));
  progress.dataSource = dataSource;
  progress.checkpoint?.();
  return { device, dataSource };
}

export async function createDemoDevice(
  deviceRequest: CreateDeviceRequest,
  source: DemoDeviceInput,
  progress: DeviceSetupProgress = {},
): Promise<DeviceSetupResult> {
  const device =
    progress.device ??
    (await deviceSetupStep("device", progress, () =>
      registerDevice({
        ...deviceRequest,
        metadata: {
          ...(deviceRequest.metadata ?? {}),
          setupMode: "demo",
          preset: source.preset,
        },
      }),
    ));
  progress.device = device;
  progress.checkpoint?.();
  const dataSource =
    progress.dataSource ??
    (await deviceSetupStep("source", progress, () =>
      configureSource(device.id, {
        sourceType: DataSourceType.SIMULATOR,
        protocol: DataSourceProtocol.REST,
        externalId: source.externalId,
      }),
    ));
  progress.dataSource = dataSource;
  progress.checkpoint?.();
  if (!progress.simulationConfig && !progress.sourceToken)
    progress.sourceToken = await deviceSetupStep("credential", progress, async () => {
      const response = await createDataSourceToken(device.id, dataSource.id);
      if (typeof response.token !== "string" || !response.token)
        throw new SyntaxError(t("devices.credentialConfirmationIsIncomplete"));
      return response.token;
    });
  if (
    progress.simulationConfig &&
    !progress.sourceToken &&
    !progress.simulationConfig.hasSourceToken
  )
    throw new ApiError(t("devices.reviewTheSavedSimulatorSourceCredentialBeforeStarting"), 422);
  if (!progress.simulationConfig) {
    const template = await getSimulationTemplate(source.profile, source.externalId, source.preset);
    progress.simulationConfig = await deviceSetupStep("configuration", progress, () =>
      saveSimulationConfig(device.id, {
        dataSourceId: dataSource.id,
        name: t("devices.valueSimulator", { value0: deviceRequest.name }),
        profile: source.profile,
        protocol: SimulationProtocol.HTTP,
        yamlConfig: template.yamlConfig,
        sourceToken: progress.sourceToken,
      }),
    );
    progress.checkpoint?.();
  }
  if (source.startImmediately && !progress.simulationRun) {
    progress.simulationRun = await deviceSetupStep("run", progress, () =>
      startSimulation(device.id),
    );
    progress.checkpoint?.();
  }
  return {
    device,
    dataSource,
    simulationConfig: progress.simulationConfig,
    simulationRun: progress.simulationRun,
  };
}

export function defaultSourceId(mode: DeviceSourceMode, name: string) {
  const slug =
    name
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/^-|-$/g, "") || "device";
  const suffix = Math.random().toString(36).slice(2, 8);
  return `${mode === DeviceSourceMode.SIMULATOR ? "sim" : mode.toLowerCase()}-${slug}-${suffix}`;
}
