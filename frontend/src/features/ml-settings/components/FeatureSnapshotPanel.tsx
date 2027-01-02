import { codeLabel } from "../../../shared/codeLabel";
import {
  DEFAULT_FEATURE_TEMPLATE_ID,
  DEFAULT_FEATURE_TEMPLATE_VERSION,
  MAX_HORIZON_DAYS,
} from "../model/trainingTemplates";
import { Trans, useTranslation } from "react-i18next";
import type { MlFeatureSnapshotResponse } from "../../../analytics/mlFeatureSnapshotsApi";
import {
  MlLifecycleAction,
  type MlArchiveOrDelete,
} from "../../../analytics/mlLifecycleActionContract";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import type { useFeatureSnapshotDraft } from "../hooks/useFeatureSnapshotDraft";
import type { DatasetLifecycleKind, WorkflowMode } from "../model/mlConsolePresentation";

/** Generates feature snapshots of a dataset and lists the existing ones. */
export function FeatureSnapshotPanel({
  draft,
  snapshots,
  generating,
  onGenerate,
  onLifecycle,
  isLifecyclePending,
}: {
  draft: ReturnType<typeof useFeatureSnapshotDraft>;
  snapshots: MlFeatureSnapshotResponse[];
  generating?: boolean;
  onGenerate: () => void;
  onLifecycle: (
    kind: DatasetLifecycleKind,
    id: string,
    action: MlArchiveOrDelete,
    label: string,
  ) => Promise<void>;
  isLifecyclePending?: (kind: string, id: string, action: string) => boolean;
}) {
  const { t } = useTranslation();
  const {
    modelFamily,
    horizonDays,
    featureTemplateId,
    featureTemplateVersion,
    rollingWindowSize,
    missingGapSeconds,
    featureFamiliesText,
  } = draft.values;
  return (
    <section className="ml-inline-panel">
      <h3>{t("features.featureSnapshot")}</h3>
      <div className="ml-form-grid">
        <label>
          {t("design.modelFamily")}{" "}
          <select
            value={modelFamily}
            onChange={(event) => draft.chooseModelFamily(event.target.value as WorkflowMode)}
          >
            <option value={MlModelFamily.ANOMALY_DETECTION}>
              {t("features.anomalyDetection")}
            </option>
            <option value={MlModelFamily.FAILURE_PREDICTION}>
              {t("design.failurePrediction")}
            </option>
          </select>
        </label>
        <label>
          {t("features.featureTemplate")}{" "}
          <select
            value={featureTemplateId}
            onChange={(event) => draft.update({ featureTemplateId: event.target.value })}
          >
            <option value={DEFAULT_FEATURE_TEMPLATE_ID}>{t("devices.genericAppliance")}</option>
            <option value="fridge-freezer">{t("features.fridgeFreezer")}</option>
          </select>
        </label>
        <label>
          {t("features.templateVersion")}{" "}
          <input
            value={featureTemplateVersion}
            onChange={(event) => draft.update({ featureTemplateVersion: event.target.value })}
          />
        </label>
        <label>
          {t("features.rollingWindow")}{" "}
          <input
            min="1"
            type="number"
            value={rollingWindowSize}
            onChange={(event) => draft.update({ rollingWindowSize: Number(event.target.value) })}
          />
        </label>
        <label>
          {t("features.maxGapSeconds")}{" "}
          <input
            min="1"
            type="number"
            value={missingGapSeconds}
            onChange={(event) => draft.update({ missingGapSeconds: Number(event.target.value) })}
          />
        </label>
        {modelFamily === MlModelFamily.FAILURE_PREDICTION && (
          <label>
            {t("features.snapshotHorizonDays")}{" "}
            <input
              min="1"
              max={MAX_HORIZON_DAYS}
              type="number"
              value={horizonDays}
              onChange={(event) => draft.update({ horizonDays: Number(event.target.value) })}
              required
            />
          </label>
        )}
      </div>
      {modelFamily === MlModelFamily.FAILURE_PREDICTION && (
        <div className="ml-readout">
          <strong>{t("features.failureFeatureSnapshot")}</strong>
          <span>{t("features.useTheSameHorizonAsGeneratedLabelsAndFailurePrediction")}</span>
        </div>
      )}
      <label>
        {t("features.featureFamilies")}{" "}
        <textarea
          className="ml-compact-editor"
          value={featureFamiliesText}
          onChange={(event) => draft.update({ featureFamiliesText: event.target.value })}
        />
      </label>
      <div className="action-row action-row-start">
        <button
          className="primary-button"
          disabled={generating || !draft.valid}
          onClick={onGenerate}
          type="button"
        >
          {t("features.generateFeatureSnapshot")}
        </button>
      </div>
      {snapshots.length === 0 ? (
        <div className="empty-state">
          {t("features.noFeatureSnapshotsGeneratedForThisDatasetYet")}
        </div>
      ) : (
        snapshots.map((snapshot) => (
          <div className="ml-readout" key={snapshot.id}>
            <FeatureSnapshotSummary snapshot={snapshot} />
            <div className="action-row action-row-start">
              <button
                aria-label={t("features.archiveSnapshotValue", { value0: snapshot.id })}
                className="ghost-button"
                disabled={isLifecyclePending?.("snapshot", snapshot.id, MlLifecycleAction.ARCHIVE)}
                onClick={() =>
                  void onLifecycle(
                    "snapshot",
                    snapshot.id,
                    MlLifecycleAction.ARCHIVE,
                    t("features.featureSnapshotRecord"),
                  )
                }
                type="button"
              >
                {t("features.archiveSnapshot")}
              </button>
              <button
                aria-label={t("features.deleteSnapshotValue", { value0: snapshot.id })}
                className="ghost-button"
                disabled={isLifecyclePending?.("snapshot", snapshot.id, MlLifecycleAction.DELETE)}
                onClick={() =>
                  void onLifecycle(
                    "snapshot",
                    snapshot.id,
                    MlLifecycleAction.DELETE,
                    t("features.featureSnapshotRecord"),
                  )
                }
                type="button"
              >
                {t("features.deleteSnapshot")}
              </button>
            </div>
          </div>
        ))
      )}
    </section>
  );
}

function FeatureSnapshotSummary({ snapshot }: { snapshot: MlFeatureSnapshotResponse }) {
  const { t } = useTranslation();
  return (
    <div className={snapshot.rejectedRowCount > 0 ? "warning-message" : "success-message"}>
      <dl className="detail-list">
        <div>
          <dt>{t("features.snapshotId")}</dt>
          <dd className="mono-value">{snapshot.id}</dd>
        </div>
        <div>
          <dt>{t("features.family")}</dt>
          <dd>{codeLabel(snapshot.modelFamily ?? MlModelFamily.ANOMALY_DETECTION)}</dd>
        </div>
        <div>
          <dt>{t("features.horizon")}</dt>
          <dd>
            {snapshot.horizonDays
              ? t("common.dayCount", { count: snapshot.horizonDays })
              : t("features.notRequired")}
          </dd>
        </div>
        <div>
          <dt>{t("features.rows")}</dt>
          <dd>
            <Trans
              i18nKey="features.readyRejected"
              values={{ value0: snapshot.rowCount, value1: snapshot.rejectedRowCount }}
            />
          </dd>
        </div>
        <div>
          <dt>{t("features.featureSchemaHash")}</dt>
          <dd className="mono-value">{snapshot.featureSchemaHash}</dd>
        </div>
        <div>
          <dt>{t("features.featureDataHash")}</dt>
          <dd className="mono-value">{snapshot.featureDataHash ?? t("features.pending")}</dd>
        </div>
        <div>
          <dt>{t("features.featureConfigHash")}</dt>
          <dd className="mono-value">{snapshot.featureConfigHash ?? t("features.pending")}</dd>
        </div>
        <div>
          <dt>{t("features.artifactUri")}</dt>
          <dd className="mono-value">{snapshot.artifactUri}</dd>
        </div>
        <div>
          <dt>{t("features.immutableRows")}</dt>
          <dd className="mono-value">
            {snapshot.immutableRowReference ?? t("aiAgent.unavailable")}
          </dd>
        </div>
        <div>
          <dt>{t("features.template")}</dt>
          <dd>
            {snapshot.featureTemplateId ?? DEFAULT_FEATURE_TEMPLATE_ID} /{" "}
            {snapshot.featureTemplateVersion ?? DEFAULT_FEATURE_TEMPLATE_VERSION}
          </dd>
        </div>
      </dl>
    </div>
  );
}
