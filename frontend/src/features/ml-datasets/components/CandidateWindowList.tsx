import { CUSTOM_TIME_RANGE } from "../../../shared/filterValues";
import { Trans, useTranslation } from "react-i18next";
import type { MlDatasetWorkbenchPreviewResponse } from "../../../analytics/mlDatasetPreviewContract";
import type { DatasetWorkbenchDraft } from "../model/datasetWorkbench.types";
import {
  formatDateTime,
  formatNumber,
  formatPercent,
  formatSeconds,
  statusLabel,
  workbenchStatusClass,
} from "../model/datasetWorkbenchFormat";
import { isoToDateTimeLocal } from "../model/datasetWorkbench.utils";

export function CandidateWindowList({
  draft,
  preview,
  onPatch,
}: {
  draft: DatasetWorkbenchDraft;
  preview: MlDatasetWorkbenchPreviewResponse | null;
  onPatch: (patch: Partial<DatasetWorkbenchDraft>, affectsPreview?: boolean) => void;
}) {
  const { t } = useTranslation();
  const candidates = preview?.candidateWindows ?? [];

  return (
    <section className="workbench-section" aria-labelledby="workbench-candidates-title">
      <div className="workbench-section-header">
        <div>
          <h3 id="workbench-candidates-title">{t("features.candidateWindows")}</h3>
          <span>
            <Trans
              i18nKey="features.previewRecommendations2"
              values={{ value0: candidates.length }}
            />
          </span>
        </div>
      </div>
      {candidates.length === 0 ? (
        <div className="empty-state">
          {t("features.noCandidateWindowsReturnedForTheCurrentScope")}
        </div>
      ) : (
        <div className="workbench-candidate-list">
          {candidates.map((candidate) => {
            const selected = candidate.id === draft.selectedCandidateId;
            return (
              <article
                className={`workbench-candidate-card ${selected ? "workbench-candidate-card-selected" : ""}`}
                key={candidate.id}
              >
                <div className="workbench-candidate-title">
                  <div>
                    <strong>{statusLabel(candidate.kind)}</strong>
                    <span>
                      {formatDateTime(candidate.from)} - {formatDateTime(candidate.to)}
                    </span>
                  </div>
                  <span
                    className={`workbench-status-pill ${workbenchStatusClass(candidate.status)}`}
                  >
                    {statusLabel(candidate.status)}
                  </span>
                </div>
                <dl className="workbench-candidate-grid">
                  <div>
                    <dt>{t("features.score")}</dt>
                    <dd>{formatPercent(candidate.score)}</dd>
                  </div>
                  <div>
                    <dt>{t("features.samples")}</dt>
                    <dd>{formatNumber(candidate.sampleCount)}</dd>
                  </div>
                  <div>
                    <dt>{t("features.coverage")}</dt>
                    <dd>{formatPercent(candidate.coverageRatio)}</dd>
                  </div>
                  <div>
                    <dt>{t("features.maxGap")}</dt>
                    <dd>{formatSeconds(candidate.maxSamplingGapSeconds)}</dd>
                  </div>
                  <div>
                    <dt>{t("features.labels")}</dt>
                    <dd>
                      <Trans
                        i18nKey="features.positiveNormal"
                        values={{
                          value0: candidate.positiveLabels,
                          value1: candidate.normalLabels,
                        }}
                      />
                    </dd>
                  </div>
                  <div>
                    <dt>{t("features.excluded")}</dt>
                    <dd>
                      <Trans
                        i18nKey="features.maintenanceUnobservable"
                        values={{
                          value0: candidate.maintenanceExcludedLabels,
                          value1: candidate.unobservableLabels,
                        }}
                      />
                    </dd>
                  </div>
                </dl>
                <p>{candidate.explanation}</p>
                {candidate.blockingReasons.length > 0 && (
                  <div className="error-message">{candidate.blockingReasons.join(" ")}</div>
                )}
                {candidate.warningReasons.length > 0 && (
                  <div className="warning-message">{candidate.warningReasons.join(" ")}</div>
                )}
                <button
                  className="ghost-button"
                  onClick={() =>
                    onPatch({
                      from: isoToDateTimeLocal(candidate.from),
                      to: isoToDateTimeLocal(candidate.to),
                      quickRange: CUSTOM_TIME_RANGE,
                      selectedCandidateId: candidate.id,
                    })
                  }
                  type="button"
                >
                  {t("features.useWindow")}
                </button>
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}
