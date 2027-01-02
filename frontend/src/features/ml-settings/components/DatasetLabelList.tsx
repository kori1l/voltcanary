import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { MlLabel, MlLabelAudit, MlLabelType } from "../../../analytics/mlLabelsApi";
import type { useEntityCommands } from "../../../components/useEntityCommands";
import type { Device } from "../../../devices/devicesApi";
import i18n from "../../../i18n";
import { labelOptions, summarizeLabels } from "../model/mlConsolePresentation";

/** Labels of one dataset with their coverage, corrections and audit trail. */
export function DatasetLabelList(props: {
  labels: MlLabel[];
  audit: MlLabelAudit[];
  devices: Device[];
  commands: ReturnType<typeof useEntityCommands>;
  onCorrect: (label: MlLabel, nextLabel: MlLabelType) => Promise<void>;
  onAudit: (labelId: string) => Promise<void>;
  onDelete: (label: MlLabel) => Promise<void>;
  isDeletePending?: (id: string) => boolean;
}) {
  const { t } = useTranslation();
  const coverage = summarizeLabels(props.labels);
  const scopedAudit = props.audit.filter((item) =>
    props.labels.some((label) => label.id === item.labelId),
  );
  return (
    <section className="panel">
      <h2>{t("features.datasetLabels")}</h2>
      {props.labels.length > 0 && (
        <dl className="ml-quality-grid">
          <div>
            <dt>{t("features.labelCoverage")}</dt>
            <dd>
              <Trans i18nKey="features.labels3" values={{ value0: props.labels.length }} />
            </dd>
          </div>
          <div>
            <dt>{t("features.positiveLabels")}</dt>
            <dd>{coverage.positive}</dd>
          </div>
          <div>
            <dt>{t("features.outcomeLabels")}</dt>
            <dd>{coverage.outcome}</dd>
          </div>
          <div>
            <dt>{t("features.unknownUnresolved")}</dt>
            <dd>{coverage.unresolved}</dd>
          </div>
          <div>
            <dt>{t("features.falsePositives")}</dt>
            <dd>{coverage.falsePositive}</dd>
          </div>
        </dl>
      )}
      {props.labels.length === 0 ? (
        <div className="empty-state">{t("features.noLabelsLoadedForTheSelectedDataset")}</div>
      ) : (
        props.labels.map((item) => (
          <div className="ml-model-row" key={item.id}>
            <div>
              <strong>
                {codeLabel(item.label)} / {item.metricName ?? t("features.metric")}
              </strong>
              <span>
                {props.devices.find((device) => device.id === item.deviceId)?.name ??
                  item.externalDeviceKey ??
                  t("features.deviceContextUnavailable")}{" "}
                / {codeLabel(item.source)} / {item.reason ?? t("features.noReason")}
              </span>
              <small>
                {new Date(item.labelStartAt).toLocaleString(i18n.resolvedLanguage)} -{" "}
                {new Date(item.labelEndAt).toLocaleString(i18n.resolvedLanguage)}
              </small>
              {item.lineageHash && (
                <small className="mono-value">
                  <Trans
                    i18nKey="features.h3"
                    values={{
                      value0: item.horizonDays,
                      value1: item.generationVersion,
                      value2: item.lineageHash,
                    }}
                  />
                </small>
              )}
            </div>
            <div className="action-row">
              <select
                disabled={props.commands.isPending(`label:${item.id}:correct`)}
                aria-label={t("features.correctLabelValue", { value0: item.id })}
                value={item.label}
                onChange={(event) => void props.onCorrect(item, event.target.value as MlLabelType)}
              >
                {labelOptions.map((value) => (
                  <option key={value} value={value}>
                    {codeLabel(value)}
                  </option>
                ))}
              </select>
              <button
                className="ghost-button"
                onClick={() => void props.onAudit(item.id)}
                type="button"
              >
                {t("features.audit")}
              </button>
              <button
                className="ghost-button"
                disabled={props.isDeletePending?.(item.id)}
                onClick={() => void props.onDelete(item)}
                type="button"
              >
                {t("devices.delete")}
              </button>
            </div>
          </div>
        ))
      )}
      {scopedAudit.length > 0 && (
        <>
          <h3>{t("features.auditTrail")}</h3>
          {scopedAudit.map((item) => (
            <div className="ml-readout" key={item.id}>
              <strong>
                {item.previousLabel ?? t("features.new")} {"->"} {item.newLabel}
              </strong>
              <span>
                {item.reason ?? t("features.noReason")} /{" "}
                {new Date(item.editedAt).toLocaleString(i18n.resolvedLanguage)}
              </span>
            </div>
          ))}
        </>
      )}
    </section>
  );
}
