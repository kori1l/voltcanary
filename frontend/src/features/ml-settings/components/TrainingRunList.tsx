import { codeLabel } from "../../../shared/codeLabel";
import { useTranslation } from "react-i18next";
import type { MlArchiveOrDelete } from "../../../analytics/mlLifecycleActionContract";
import { MlLifecycleAction } from "../../../analytics/mlLifecycleActionContract";
import type { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import {
  cancelTrainingRun,
  MlTrainingRunStatus,
  retryTrainingRun,
  trainingPageSize,
  type MlTrainingRun,
} from "../../../analytics/mlTrainingApi";
import { PageNavigation } from "../../../components/PageNavigation";
import type { useEntityCommands } from "../../../components/useEntityCommands";
import { isOneOf } from "../../../shared/valueMembership";
import { StatusFilterSelect } from "./MlLifecycleFilter";

/** Training runs with the actions that each run status allows. */
export function TrainingRunList(props: {
  runs: MlTrainingRun[];
  /** Runs returned by a command, shown until the list itself is loaded again. */
  savedRuns: Record<string, MlTrainingRun>;
  commands: ReturnType<typeof useEntityCommands>;
  available?: boolean;
  page?: number;
  hasMore?: boolean;
  loading?: boolean;
  onPageChange?: (page: number) => void;
  statusFilter: MlLifecycleStatusFilter;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  isLifecyclePending?: (id: string, action: string) => boolean;
  onLifecycle: (run: MlTrainingRun, action: MlArchiveOrDelete) => Promise<void>;
  onSaved: (run: MlTrainingRun) => void;
  onChanged: () => Promise<void>;
}) {
  const { t } = useTranslation();
  return (
    <section className="panel">
      <div className="section-header">
        <div>
          <h2>{t("features.trainingRuns")}</h2>
        </div>
        <StatusFilterSelect
          label={t("features.trainingStatusFilter")}
          value={props.statusFilter}
          onChange={props.onFilterChange}
        />
      </div>
      {props.onPageChange ? (
        <PageNavigation
          offset={(props.page ?? 0) * trainingPageSize}
          size={trainingPageSize}
          hasMore={props.hasMore ?? false}
          loading={props.loading ?? false}
          loaded={props.runs.length}
          onChange={(offset) => props.onPageChange?.(offset / trainingPageSize)}
        />
      ) : null}
      {props.available === false ? (
        <p>{t("features.trainingRecordsUnavailableOrLoading")}</p>
      ) : props.runs.length === 0 ? (
        <div className="empty-state">{t("features.noTrainingRunsYet")}</div>
      ) : (
        props.runs.map((record) => {
          const run = props.savedRuns[record.id] ?? record;
          return (
            <div className="ml-readout" key={run.id}>
              <strong>
                {codeLabel(run.modelFamily)} / {run.algorithm}
              </strong>
              <span>
                {codeLabel(run.status)} /{" "}
                {run.logSummary ?? run.failureReason ?? t("features.waitingForWorker")}
              </span>
              <div className="action-row action-row-start">
                {isOneOf(run.status, [MlTrainingRunStatus.QUEUED, MlTrainingRunStatus.RUNNING]) && (
                  <button
                    aria-label={t("features.cancelTrainingRunValue", { value0: run.id })}
                    className="ghost-button"
                    disabled={props.commands.isPending(`run:${run.id}:cancel`)}
                    onClick={() =>
                      void props.commands.run(`run:${run.id}:cancel`, {
                        label: t("features.cancelTraining"),
                        mutate: () => cancelTrainingRun(run.id),
                        onCommitted: props.onSaved,
                        refresh: props.onChanged,
                      })
                    }
                    type="button"
                  >
                    {t("components.cancel")}
                  </button>
                )}
                {isOneOf(run.status, [
                  MlTrainingRunStatus.FAILED,
                  MlTrainingRunStatus.CANCELED,
                ]) && (
                  <button
                    aria-label={t("features.retryTrainingRunValue", { value0: run.id })}
                    className="ghost-button"
                    disabled={props.commands.isPending(`run:${run.id}:retry`)}
                    onClick={() =>
                      void props.commands.run(`run:${run.id}:retry`, {
                        label: t("features.retryTraining"),
                        mutate: () => retryTrainingRun(run.id),
                        onCommitted: props.onSaved,
                        refresh: props.onChanged,
                      })
                    }
                    type="button"
                  >
                    {t("components.retry")}
                  </button>
                )}
                {isOneOf(run.status, [
                  MlTrainingRunStatus.SUCCEEDED,
                  MlTrainingRunStatus.FAILED,
                  MlTrainingRunStatus.CANCELED,
                ]) && (
                  <button
                    aria-label={t("features.archiveTrainingRunValue", { value0: run.id })}
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(run.id, MlLifecycleAction.ARCHIVE)}
                    onClick={() => void props.onLifecycle(run, MlLifecycleAction.ARCHIVE)}
                    type="button"
                  >
                    {t("features.archive")}
                  </button>
                )}
                {isOneOf(run.status, [
                  MlTrainingRunStatus.FAILED,
                  MlTrainingRunStatus.CANCELED,
                ]) && (
                  <button
                    aria-label={t("features.deleteTrainingRunValue", { value0: run.id })}
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(run.id, MlLifecycleAction.DELETE)}
                    onClick={() => void props.onLifecycle(run, MlLifecycleAction.DELETE)}
                    type="button"
                  >
                    {t("devices.delete")}
                  </button>
                )}
              </div>
            </div>
          );
        })
      )}
    </section>
  );
}
