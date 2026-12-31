import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import { isOneOf } from "../../../shared/valueMembership";
import {
  MlHorizonLabelGenerationStatus,
  generateHorizonLabels,
  getHorizonLabelGenerationStatus,
  type MlHorizonLabelGenerationResponse,
} from "../../../analytics/mlLabelsApi";
import { useTranslation } from "react-i18next";
import { t as translate, t } from "../../../i18n";
import { useRef, useState, useEffectEvent } from "react";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import {
  draftScope,
  readPrivateLegacyDraft,
  readScopedDraft,
  saveScopedDraft,
  scopedDraftKey,
} from "../../../components/scopedDrafts";

const LABEL_GENERATION_POLL_INTERVAL_MS = 2500;

export function useHorizonLabelGeneration({
  accountId,
  datasetVersionId,
  horizonDays,
  includePreventiveMaintenance,
  onChanged,
  setError,
}: {
  accountId: string | null;
  datasetVersionId: string;
  horizonDays: number;
  includePreventiveMaintenance: boolean;
  onChanged: (datasetVersionId: string) => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const scope = draftScope(
    accountId,
    `horizon-labels.${datasetVersionId}`,
    `${horizonDays}.failure-outcome-v1.${includePreventiveMaintenance}`,
  );
  const scopeKey = scope
    ? scopedDraftKey(scope)
    : `volatile.${accountId}.${datasetVersionId}.${horizonDays}.${includePreventiveMaintenance}`;
  const generation = useRef(0);
  const [storedJob, setStoredJob] = useState<{
    scope: string;
    job: MlHorizonLabelGenerationResponse | null;
  }>({ scope: scopeKey, job: null });
  const generationJob = storedJob.scope === scopeKey ? storedJob.job : null;
  const setGenerationJob = (job: MlHorizonLabelGenerationResponse | null) =>
    setStoredJob({ scope: scopeKey, job });
  const jobActive = isActiveHorizonJob(generationJob);
  const [generationStatusMessage, setGenerationStatusMessage] = useState<string | null>(null);
  const starting = useRef(false);
  const [generationStarting, setGenerationStarting] = useState(false);

  const pollGenerationStatus = useEffectEvent(() => refreshGenerationStatus(false));
  useTriggeredEffect([generationJob?.jobId], [jobActive], () => {
    if (!jobActive) return;
    const intervalId = window.setInterval(() => {
      void pollGenerationStatus();
    }, LABEL_GENERATION_POLL_INTERVAL_MS);
    return () => window.clearInterval(intervalId);
  });

  const restoreJob = useEffectEvent(() => {
    generation.current++;
    setGenerationJob(null);
    setGenerationStatusMessage(null);
    if (!datasetVersionId) {
      return;
    }
    const decode = (value: Record<string, unknown>): MlHorizonLabelGenerationResponse | null =>
      typeof value.jobId === "string" &&
      value.datasetVersionId === datasetVersionId &&
      value.horizonDays === horizonDays &&
      value.includePreventiveMaintenance === includePreventiveMaintenance &&
      isOneOf(String(value.status), [
        MlHorizonLabelGenerationStatus.QUEUED,
        MlHorizonLabelGenerationStatus.RUNNING,
        MlHorizonLabelGenerationStatus.COMPLETED,
        MlHorizonLabelGenerationStatus.FAILED,
      ])
        ? ({
            ...value,
            result: null,
            failureReason: null,
            message: null,
          } as unknown as MlHorizonLabelGenerationResponse)
        : null;
    const job =
      readScopedDraft(scope, decode) ??
      readPrivateLegacyDraft(
        scope,
        horizonJobStorageKey(datasetVersionId, horizonDays, includePreventiveMaintenance),
        decode,
        jobFields,
      );
    if (job) {
      setGenerationJob(job);
      setGenerationStatusMessage(
        translate("features.lastRecordedStateValue", { value0: horizonJobStatusMessage(job) }),
      );
    }
  });
  useTriggeredEffect([scopeKey], [], () => restoreJob());

  async function generateLabels() {
    const epoch = generation.current;
    if (starting.current || isActiveHorizonJob(generationJob)) return;
    if (!datasetVersionId) {
      setError(t("features.selectADatasetVersionBeforeGeneratingLabels"));
      return;
    }
    setGenerationStatusMessage(t("features.startingHorizonLabelGeneration"));
    starting.current = true;
    setGenerationStarting(true);
    setError(null);
    try {
      const job = await generateHorizonLabels({
        datasetVersionId,
        horizonDays,
        generationVersion: "failure-outcome-v1",
        includePreventiveMaintenance,
      });
      await applyGenerationJob(job, epoch);
    } catch (error) {
      if (isGatewayTimeout(error)) {
        setGenerationStatusMessage(t("features.labelGenerationStartTimedOutBeforeAJobId"));
        return;
      }
      setGenerationStatusMessage(null);
      setError(safeMlError(error));
    } finally {
      starting.current = false;
      setGenerationStarting(false);
    }
  }

  async function refreshGenerationStatus(manual = true) {
    const epoch = generation.current;
    if (!generationJob?.jobId) {
      if (manual) {
        setGenerationStatusMessage(t("features.startLabelGenerationBeforeCheckingStatus"));
      }
      return;
    }
    try {
      const job = await getHorizonLabelGenerationStatus(generationJob.jobId);
      await applyGenerationJob(job, epoch);
    } catch {
      if (manual) {
        setGenerationStatusMessage(
          t("features.statusRefreshFailedLastKnownGenerationStateIsStill"),
        );
      }
    }
  }

  async function applyGenerationJob(job: MlHorizonLabelGenerationResponse, epoch: number) {
    if (
      job.datasetVersionId !== datasetVersionId ||
      job.horizonDays !== horizonDays ||
      job.includePreventiveMaintenance !== includePreventiveMaintenance
    )
      return;
    saveScopedDraft(scope, job, jobFields);
    if (epoch !== generation.current) return;
    setGenerationJob(job);
    if (job.status === MlHorizonLabelGenerationStatus.COMPLETED && job.result) {
      setGenerationStatusMessage(horizonJobStatusMessage(job));
      await onChanged(job.datasetVersionId);
      return;
    }
    setGenerationStatusMessage(horizonJobStatusMessage(job));
  }

  return {
    generationJob,
    generationStatusMessage,
    generationResult: generationJob?.result ?? null,
    generationActive: generationStarting || isActiveHorizonJob(generationJob),
    generateLabels,
    refreshGenerationStatus,
  };
}

function isGatewayTimeout(error: unknown) {
  return error instanceof Error && /gateway timeout|504|timeout/i.test(error.message);
}

function isActiveHorizonJob(job: MlHorizonLabelGenerationResponse | null) {
  return (
    job?.status === MlHorizonLabelGenerationStatus.QUEUED ||
    job?.status === MlHorizonLabelGenerationStatus.RUNNING
  );
}

function horizonJobStorageKey(
  datasetVersionId: string,
  horizonDays: number,
  includePreventiveMaintenance: boolean,
) {
  return `voltcanary.horizonLabelJob.${datasetVersionId}.${horizonDays}.failure-outcome-v1.${includePreventiveMaintenance}`;
}
const jobFields = [
  "jobId",
  "datasetVersionId",
  "status",
  "submittedAt",
  "startedAt",
  "completedAt",
  "progress",
  "horizonDays",
  "generationVersion",
  "includePreventiveMaintenance",
  "inputLineageHash",
];

function horizonJobStatusMessage(job: MlHorizonLabelGenerationResponse) {
  if (job.status === MlHorizonLabelGenerationStatus.COMPLETED && job.result) {
    return t("features.generatedValueLabelsReviewCoverageBeforeTraining", {
      value0: job.result.generatedLabels,
    });
  }
  if (job.status === MlHorizonLabelGenerationStatus.FAILED) {
    return job.failureReason
      ? t("features.generationFailedValue", { value0: job.failureReason })
      : t("features.generationFailedundefined");
  }
  return t("features.valueHorizonLabelGenerationValue", {
    value0: humanizeKey(job.status),
    value1: job.progress !== null ? ` (${job.progress}%)` : "",
  });
}

function humanizeKey(value: string) {
  const text = value.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase();
  return text.replace(/^./, (match) => match.toUpperCase());
}
