import { MlModelFamily } from "../../../analytics/mlModelContract";
import {
  MlWorkbenchStatus,
  type MlDatasetWorkbenchPreviewResponse,
} from "../../../analytics/mlDatasetPreviewContract";
import i18n from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import {
  type DatasetWorkbenchDraft,
  DatasetWorkbenchPreviewStatus,
  type DatasetWorkbenchValidation,
} from "../model/datasetWorkbench.types";
import {
  formatNumber,
  formatPercent,
  humanizeModelFamily,
  statusLabel,
  workbenchStatusClass,
} from "../model/datasetWorkbenchFormat";

export function DatasetReadinessPanel({
  draft,
  preview,
  previewStatus,
  validation,
}: {
  draft: DatasetWorkbenchDraft;
  preview: MlDatasetWorkbenchPreviewResponse | null;
  previewStatus: DatasetWorkbenchPreviewStatus;
  validation: DatasetWorkbenchValidation;
}) {
  const { t } = useTranslation();
  const selectedMetrics = draft.selectedMetrics.length;
  const finalStatus =
    previewStatus === DatasetWorkbenchPreviewStatus.READY && preview
      ? preview.status
      : previewStatus.toUpperCase();

  return (
    <section
      className="workbench-section workbench-readiness"
      aria-labelledby="workbench-readiness-title"
    >
      <div className="workbench-section-header">
        <div>
          <h3 id="workbench-readiness-title">{t("features.readiness")}</h3>
          <span>{validation.createDisabledReason ?? t("features.freshPreviewCanBeCommitted")}</span>
        </div>
        <span className={`workbench-status-pill ${workbenchStatusClass(finalStatus)}`}>
          {statusLabel(finalStatus)}
        </span>
      </div>
      <dl className="workbench-summary-grid">
        <div>
          <dt>{t("features.scope")}</dt>
          <dd>
            <Trans i18nKey="features.devices2" values={{ value0: draft.deviceIds.length }} />
          </dd>
        </div>
        <div>
          <dt>{t("features.metrics")}</dt>
          <dd>
            <Trans i18nKey="features.selected3" values={{ value0: selectedMetrics }} />
          </dd>
        </div>
        <div>
          <dt>{t("features.family")}</dt>
          <dd>{humanizeModelFamily(draft.modelFamily)}</dd>
        </div>
        <div>
          <dt>{t("features.horizon")}</dt>
          <dd>
            {draft.modelFamily === MlModelFamily.FAILURE_PREDICTION
              ? t("common.dayCount", { count: draft.horizonDays })
              : t("features.notRequired")}
          </dd>
        </div>
      </dl>
      {preview?.qualityGates.length ? (
        <div className="workbench-gate-list">
          <h4>{t("features.dataQualityGates")}</h4>
          {preview.qualityGates.map((gate) => (
            <article key={gate.key}>
              <span className={`workbench-status-pill ${workbenchStatusClass(gate.status)}`}>
                {statusLabel(gate.status)}
              </span>
              <div>
                <strong>{gate.label}</strong>
                <span>{gate.message}</span>
                <small>
                  <Trans
                    i18nKey="features.observedThreshold"
                    values={{
                      value0: formatGateValue(gate.actual),
                      value1: formatGateValue(gate.threshold),
                    }}
                  />
                </small>
              </div>
            </article>
          ))}
        </div>
      ) : null}
      {preview ? (
        <div className="workbench-gate-list">
          <h4>{t("features.metricCoverage")}</h4>
          <article>
            <span className={`workbench-status-pill ${workbenchStatusClass(preview.status)}`}>
              {statusLabel(preview.status)}
            </span>
            <div>
              <strong>
                <Trans
                  i18nKey="features.availableMetrics2"
                  values={{ value0: preview.availableMetrics.length }}
                />
              </strong>
              <span>
                <Trans
                  i18nKey="features.areUsableWithCurrentGates2"
                  values={{
                    value0: preview.availableMetrics.filter(
                      (metric) => metric.status !== MlWorkbenchStatus.BLOCKED,
                    ).length,
                  }}
                />
              </span>
            </div>
          </article>
        </div>
      ) : null}
      {draft.modelFamily === MlModelFamily.FAILURE_PREDICTION ? (
        <div className="workbench-gate-list">
          <h4>{t("features.failureLabels")}</h4>
          {preview?.labelReadiness ? (
            <article>
              <span
                className={`workbench-status-pill ${workbenchStatusClass(preview.labelReadiness.status)}`}
              >
                {statusLabel(preview.labelReadiness.status)}
              </span>
              <div>
                <strong>
                  <Trans
                    i18nKey="features.dayHorizonReadiness2"
                    values={{ value0: preview.labelReadiness.horizonDays ?? draft.horizonDays }}
                  />
                </strong>
                <span>
                  <Trans
                    i18nKey="features.positiveNormalUnresolved"
                    values={{
                      value0: preview.labelReadiness.positiveLabels,
                      value1: preview.labelReadiness.normalLabels,
                      value2: preview.labelReadiness.unresolvedLabels,
                    }}
                  />
                </span>
                <small>
                  <Trans
                    i18nKey="features.coverageUnobservableRows"
                    values={{
                      value0: formatPercent(preview.labelReadiness.coverageRatio),
                      value1: formatNumber(preview.labelReadiness.unobservableRows),
                    }}
                  />
                </small>
              </div>
            </article>
          ) : (
            <div className="warning-message">
              {t("features.failurePredictionPreviewHasNotReturnedHorizonLabelReadiness")}
            </div>
          )}
        </div>
      ) : null}
      <div className="workbench-gate-list">
        <h4>{t("features.downstreamCompatibility")}</h4>
        <article>
          <span
            className={`workbench-status-pill ${validation.createDisabled ? "workbench-status-warning" : "workbench-status-ready"}`}
          >
            {validation.createDisabled ? t("features.review") : t("features.ready")}
          </span>
          <div>
            <strong>{t("features.featureSnapshotDefaults")}</strong>
            <span>
              {humanizeModelFamily(draft.modelFamily)}
              {draft.modelFamily === MlModelFamily.FAILURE_PREDICTION
                ? ` / ${t("common.dayCount", { count: draft.horizonDays })}`
                : ""}
            </span>
          </div>
        </article>
      </div>
      {validation.blockingReasons.length > 0 && (
        <div className="error-message">
          <strong>{t("features.blockingReasons")}</strong>
          <ul>
            {[...new Set(validation.blockingReasons)].map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </div>
      )}
      {validation.warningReasons.length > 0 && (
        <div className="warning-message">
          <strong>{t("features.warnings")}</strong>
          <ul>
            {[...new Set(validation.warningReasons)].map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}

function formatGateValue(value: unknown) {
  if (typeof value === "number") {
    return Number.isInteger(value)
      ? value.toLocaleString(i18n.resolvedLanguage)
      : value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 2 });
  }
  if (value === null || value === undefined) {
    return "N/A";
  }
  if (typeof value === "object") {
    return JSON.stringify(value);
  }
  return String(value);
}
