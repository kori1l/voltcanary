import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import { t as translate, t } from "../../../i18n";
import { useTranslation } from "react-i18next";
import { useMlScopeSettings } from "./useMlScopeSettings";
import { useEffect, useRef, useState, useEffectEvent } from "react";
import {
  getMlDatasetVersion,
  listMlDatasets,
  datasetPageSize,
} from "../../../analytics/mlDatasetsApi";
import {
  listDeploymentPolicies,
  type MlDeploymentPolicy,
} from "../../../analytics/mlDeploymentPoliciesApi";
import {
  listFeatureSnapshots,
  type MlFeatureSnapshotResponse,
} from "../../../analytics/mlFeatureSnapshotsApi";
import {
  listMlLabels,
  type MlLabel,
  type MlLabelAudit,
  getMlLabelAudit,
} from "../../../analytics/mlLabelsApi";
import { listMlModels } from "../../../analytics/mlModelsApi";
import {
  listTrainingRuns,
  getTrainingRun,
  trainingPageSize,
  type MlTrainingRun,
} from "../../../analytics/mlTrainingApi";
import type { MlDatasetDetail, MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import type { MlModelVersion } from "../../../analytics/mlModelContract";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { useSectionResource } from "../../../components/useSectionResource";
import { initialResource } from "../../../components/useSectionResource";
import { useEntityResources } from "../../../components/useEntityResources";

function isEmptyList(data: unknown): boolean {
  if (!Array.isArray(data)) throw new Error(t("features.inventoryUnavailableInvalidListResponse"));
  return data.length === 0;
}

export function useMlWorkspaceData({
  datasetStatusFilter,
  trainingStatusFilter,
  modelStatusFilter,
  policyStatusFilter,
  selectedTrainingRunId = "",
  selectedDatasetVersionId = "",
}: {
  datasetStatusFilter: MlLifecycleStatusFilter;
  trainingStatusFilter: MlLifecycleStatusFilter;
  modelStatusFilter: MlLifecycleStatusFilter;
  policyStatusFilter: MlLifecycleStatusFilter;
  selectedTrainingRunId?: string;
  selectedDatasetVersionId?: string;
}) {
  const { t } = useTranslation();
  const detailGeneration = useRef(0);
  const labelsGeneration = useRef(0);
  const auditGeneration = useRef(0);
  useEffect(
    () => () => {
      detailGeneration.current++;
      labelsGeneration.current++;
      auditGeneration.current++;
    },
    [],
  );
  const scope = useMlScopeSettings();
  const {
    values,
    setValues,
    effective,
    deviceId,
    setDeviceId,
    deviceMode,
    prediction,
    statusError,
    error,
    setError,
    message,
    setMessage,
    busy,
    setBusy,
    devices,
    deviceTypes,
    loadAccount,
    loadDevice,
    save,
    clearOverride,
    set,
  } = scope;
  const [datasetPaging, setDatasetPaging] = useState({ filter: datasetStatusFilter, page: 0 });
  const datasetPage = datasetPaging.filter === datasetStatusFilter ? datasetPaging.page : 0;
  const setDatasetPage = (page: number) =>
    setDatasetPaging({ filter: datasetStatusFilter, page: Math.max(0, page) });
  const datasetSection = useSectionResource<MlDatasetSummary[]>(
    `${datasetStatusFilter}:${datasetPage}`,
  );
  const datasetPageRecords = datasetSection.data ?? [];
  const selectedDataset = useSectionResource<MlDatasetSummary>(selectedDatasetVersionId);
  const datasets =
    selectedDataset.data &&
    selectedDataset.data.datasetVersionId === selectedDatasetVersionId &&
    !datasetPageRecords.some((item) => item.datasetVersionId === selectedDatasetVersionId)
      ? [...datasetPageRecords, selectedDataset.data]
      : datasetPageRecords;
  useEffect(() => {
    if (
      !selectedDatasetVersionId ||
      datasetSection.data === null ||
      datasetSection.data.some((item) => item.datasetVersionId === selectedDatasetVersionId)
    )
      return;
    void selectedDataset.load(async () => {
      const detail = await getMlDatasetVersion(selectedDatasetVersionId);
      if (detail.dataset.datasetVersionId !== selectedDatasetVersionId)
        throw new Error(translate("features.selectedDatasetVersionUnavailable"));
      return detail.dataset;
    });
  }, [selectedDatasetVersionId, datasetSection.data, selectedDataset.load]);
  const setDatasets = datasetSection.setData;
  const [datasetDetail, setDatasetDetail] = useState<MlDatasetDetail | null>(null);
  const [trainingPaging, setTrainingPaging] = useState({ filter: trainingStatusFilter, page: 0 });
  const trainingPage = trainingPaging.filter === trainingStatusFilter ? trainingPaging.page : 0;
  const setTrainingPage = (page: number) =>
    setTrainingPaging({ filter: trainingStatusFilter, page });
  const trainingSection = useSectionResource<MlTrainingRun[]>(
    `${trainingStatusFilter}:${trainingPage}`,
  );
  const trainingPageRuns = trainingSection.data ?? [];
  const selectedRun = useSectionResource<MlTrainingRun>(
    `${trainingStatusFilter}:${trainingPage}:${selectedTrainingRunId}`,
  );
  const trainingRuns =
    selectedRun.data && !trainingPageRuns.some((run) => run.id === selectedRun.data?.id)
      ? [...trainingPageRuns, selectedRun.data]
      : trainingPageRuns;
  useEffect(() => {
    if (
      trainingSection.data === null ||
      !selectedTrainingRunId ||
      trainingSection.data.some((run) => run.id === selectedTrainingRunId)
    )
      return;
    void selectedRun.load(async () => {
      const run = await getTrainingRun(selectedTrainingRunId);
      if (run.id !== selectedTrainingRunId)
        throw new Error(translate("features.selectedTrainingRunUnavailable"));
      return run;
    });
  }, [selectedTrainingRunId, trainingSection.data, selectedRun.load]);
  const setTrainingRuns = trainingSection.setData;
  const modelSection = useSectionResource<MlModelVersion[]>(modelStatusFilter);
  const models = modelSection.data ?? [];
  const setModels = modelSection.setData;
  const policySection = useSectionResource<MlDeploymentPolicy[]>(policyStatusFilter);
  const policies = policySection.data ?? [];
  const setPolicies = policySection.setData;
  const snapshotSection = useSectionResource<MlFeatureSnapshotResponse[]>();
  const featureSnapshots = snapshotSection.data ?? [];
  const setFeatureSnapshots = snapshotSection.setData;
  const labelResources = useEntityResources<MlLabel[]>("ml-labels");
  const [labelsDatasetVersionId, setLabelsDatasetVersionId] = useState("");
  const labelResource =
    labelResources.items[labelsDatasetVersionId] ?? initialResource<MlLabel[]>();
  const labels = labelResource.data ?? [];
  const setLabels = (data: MlLabel[]) => labelResources.setData(labelsDatasetVersionId, data);
  const [labelAudit, setLabelAudit] = useState<MlLabelAudit[]>([]);

  const loadWorkspace = useEffectEvent(refreshMlWorkspace);
  useTriggeredEffect(
    [
      datasetStatusFilter,
      trainingStatusFilter,
      modelStatusFilter,
      policyStatusFilter,
      trainingPage,
      datasetPage,
    ],
    [],
    () => void loadWorkspace(),
  );

  async function refreshMlWorkspace() {
    const results = await Promise.allSettled([
      datasetSection.load(() => listMlDatasets(datasetStatusFilter, datasetPage), isEmptyList),
      snapshotSection.load(async () => {
        const response = await listFeatureSnapshots();
        if (!Array.isArray(response))
          throw new Error(t("features.featureSnapshotListIsUnavailableInvalidResponse"));
        return response;
      }, isEmptyList),
      trainingSection.load(() => listTrainingRuns(trainingStatusFilter, trainingPage), isEmptyList),
      modelSection.load(() => listMlModels(modelStatusFilter), isEmptyList),
      policySection.load(() => listDeploymentPolicies(policyStatusFilter), isEmptyList),
    ]);
    return results.every((result) => result.status === "fulfilled" && result.value !== null);
  }

  async function loadDatasetDetail(datasetVersionId: string) {
    const generation = ++detailGeneration.current;
    setDatasetDetail(null);
    setBusy(true);
    setError(null);
    try {
      const response = await getMlDatasetVersion(datasetVersionId);
      if (
        !response?.dataset ||
        response.dataset.datasetVersionId !== datasetVersionId ||
        !Array.isArray(response.lineage)
      )
        throw new Error(t("features.selectedDatasetDetailUnavailableInvalidLineageResponse"));
      if (generation === detailGeneration.current) setDatasetDetail(response);
    } catch (e) {
      if (generation === detailGeneration.current) setError(safeMlError(e));
    } finally {
      if (generation === detailGeneration.current) setBusy(false);
    }
  }

  async function loadLabelAudit(labelId: string) {
    const generation = ++auditGeneration.current;
    setLabelAudit([]);
    setError(null);
    try {
      const response = await getMlLabelAudit(labelId);
      if (generation === auditGeneration.current) setLabelAudit(response);
    } catch (e) {
      if (generation === auditGeneration.current) setError(safeMlError(e));
    }
  }

  async function refreshLabels(datasetVersionId: string) {
    setLabelsDatasetVersionId(datasetVersionId);
    if (!datasetVersionId) return;
    return labelResources.load(datasetVersionId, () => listMlLabels(datasetVersionId), isEmptyList);
  }

  return {
    labelResource,
    labelsDatasetVersionId,
    selectorSections: scope.selectorSections,
    sections: [
      {
        label: t("features.datasets2"),
        id: "dataset",
        resource: datasetSection,
        retry: () =>
          datasetSection.load(() => listMlDatasets(datasetStatusFilter, datasetPage), isEmptyList),
      },
      {
        label: t("features.snapshots"),
        id: "snapshot",
        resource: snapshotSection,
        retry: () => snapshotSection.load(listFeatureSnapshots, isEmptyList),
      },
      {
        label: t("features.trainingRuns2"),
        id: "training",
        resource: trainingSection,
        retry: () =>
          trainingSection.load(
            () => listTrainingRuns(trainingStatusFilter, trainingPage),
            isEmptyList,
          ),
      },
      {
        label: t("features.models2"),
        id: "model",
        resource: modelSection,
        retry: () => modelSection.load(() => listMlModels(modelStatusFilter), isEmptyList),
      },
      {
        label: t("features.policies2"),
        id: "policy",
        resource: policySection,
        retry: () =>
          policySection.load(() => listDeploymentPolicies(policyStatusFilter), isEmptyList),
      },
    ],
    dataAvailable: {
      datasets: datasetSection.data !== null,
      models: modelSection.data !== null,
      trainingRuns: trainingSection.data !== null,
      policies: policySection.data !== null,
    },
    values,
    setValues,
    effective,
    deviceId,
    setDeviceId,
    deviceMode,
    prediction,
    statusError,
    error,
    setError,
    message,
    setMessage,
    busy,
    setBusy,
    datasets,
    datasetPageRecords,
    datasetPage,
    setDatasetPage,
    datasetHasMore: datasetPageRecords.length === datasetPageSize,
    datasetLoading: datasetSection.status === "loading" || datasetSection.refreshing,
    setDatasets,
    datasetDetail,
    setDatasetDetail,
    trainingRuns,
    trainingPageRuns,
    trainingPage,
    setTrainingPage,
    trainingHasMore: trainingPageRuns.length === trainingPageSize,
    trainingLoading: trainingSection.status === "loading" || trainingSection.refreshing,
    setTrainingRuns,
    models,
    setModels,
    policies,
    setPolicies,
    devices,
    deviceTypes,
    featureSnapshots,
    setFeatureSnapshots,
    labels,
    setLabels,
    labelAudit,
    loadAccount,
    loadDevice,
    refreshMlWorkspace,
    save,
    clearOverride,
    loadDatasetDetail,
    loadLabelAudit,
    refreshLabels,
    set,
  };
}
