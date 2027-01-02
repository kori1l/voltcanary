import { isOneOf } from "../../../shared/valueMembership";
import { PredictionSort } from "../../../dashboards/dashboardEvidenceContract";
import { MlInferenceStatus, PredictionFallbackReason } from "../../../analytics/predictionContract";
import { predictionFallbackLabel } from "../../ml-settings/model/predictionPresentation";
import { MlModelFamily } from "../../../analytics/mlModelContract";
import i18n from "../../../i18n";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";

/** A reason that is not a known code is text of the model and stays as written. */
const fallbackText = (reason: unknown) => {
  const known = Object.values(PredictionFallbackReason).find((code) => code === reason);
  return known ? predictionFallbackLabel(known) : String(reason);
};

type Row = Record<string, unknown>;
const isShare = (value: unknown): value is number =>
  typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 1;
const percent = (value: unknown) =>
  isShare(value)
    ? `${(value * 100).toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 2 })}%`
    : t("aiAgent.unavailable");
function risk(row: Row) {
  return row.modelFamily === MlModelFamily.FAILURE_PREDICTION &&
    row.predictionStatus === MlInferenceStatus.TRAINED_MODEL &&
    isShare(row.failureRiskScore)
    ? row.failureRiskScore
    : null;
}
const states: Record<string, string> = {
  get TRAINED_MODEL() {
    return t("features.trainedModel");
  },
  get BASELINE_HEURISTIC() {
    return t("features.baselineHeuristic");
  },
  get READY_HEURISTIC() {
    return t("features.baselineHeuristic");
  },
  get UNAVAILABLE() {
    return t("aiAgent.unavailable");
  },
  get INSUFFICIENT_DATA() {
    return t("features.insufficientData");
  },
};
function modelHref(row: Row) {
  if (
    row.predictionStatus !== MlInferenceStatus.TRAINED_MODEL ||
    typeof row.modelVersionId !== "string" ||
    !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(row.modelVersionId)
  )
    return null;
  const query = new URLSearchParams({ tab: "models", modelId: row.modelVersionId });
  if (isOneOf(row.modelFamily, [MlModelFamily.FAILURE_PREDICTION, MlModelFamily.ANOMALY_DETECTION]))
    query.set("family", row.modelFamily);
  return `/settings/ml?${query}`;
}

export function DashboardPredictionEvidence({
  widget,
  data,
}: {
  widget: DashboardWidget;
  data: Row;
}) {
  const { t } = useTranslation();
  const items = Array.isArray(data.rows)
    ? data.rows.filter((r): r is Row => !!r && typeof r === "object")
    : [];
  const names = new Map(
    (Array.isArray(data.devices) ? (data.devices as Row[]) : []).map((d) => [d.id, d.name]),
  );
  const ordered =
    widget.presentation.predictionSort === PredictionSort.RISK_DESC
      ? [...items].sort((a, b) => (risk(b) ?? -1) - (risk(a) ?? -1))
      : items;
  const showModel = widget.presentation.showPredictionModel === true,
    showTime = widget.presentation.showPredictionTime === true;
  return (
    <>
      <p className="dashboard-prediction-caption">
        <Trans
          i18nKey="features.storedPredictionsConfidenceIsNotMeasuredAccuracy2"
          values={{
            value0: data.hasNext
              ? ` ${t("features.showingValueOfValueSortingAppliesToThisPage", { value0: items.length, value1: String(data.total) })}`
              : "",
          }}
        />
      </p>
      {ordered.length ? (
        <div
          className="dashboard-table-scroll"
          role="region"
          aria-label={t("features.storedPredictions")}
          tabIndex={0}
        >
          <table className="dashboard-prediction-table">
            <thead>
              <tr>
                <th>{t("features.equipment")}</th>
                <th>{t("features.failureRisk")}</th>
                <th>{t("features.horizon")}</th>
                <th>{t("features.confidence")}</th>
                <th>{t("features.predictionState")}</th>
                {showModel ? <th>{t("devices.model")}</th> : null}
                {showTime ? <th>{t("features.calculated")}</th> : null}
              </tr>
            </thead>
            <tbody>
              {ordered.map((row, index) => {
                const score = risk(row),
                  id = String(row.deviceId ?? ""),
                  name = names.get(id),
                  href = modelHref(row);
                return (
                  <tr key={id + index}>
                    <td>
                      {name ? (
                        <Link to={`/devices/${encodeURIComponent(id)}`}>{String(name)}</Link>
                      ) : (
                        t("features.unavailableEquipment")
                      )}
                    </td>
                    <td>
                      <span className="dashboard-prediction-risk">
                        {score === null ? t("aiAgent.unavailable") : percent(score)}
                      </span>
                      {score !== null ? (
                        <meter
                          min={0}
                          max={1}
                          low={0.25}
                          high={0.6}
                          optimum={0}
                          value={score}
                          aria-label={t("features.failureRiskForValue", {
                            value0: String(name ?? "equipment"),
                          })}
                        />
                      ) : null}
                    </td>
                    <td>
                      {typeof row.horizonDays === "number" && row.horizonDays > 0
                        ? t("common.dayCount", { count: row.horizonDays })
                        : t("aiAgent.unavailable")}
                    </td>
                    <td>
                      {[
                        MlInferenceStatus.TRAINED_MODEL,
                        "BASELINE_HEURISTIC",
                        "READY_ML",
                        "READY_HEURISTIC",
                      ].includes(String(row.predictionStatus))
                        ? percent(row.confidence)
                        : t("aiAgent.unavailable")}
                    </td>
                    <td>
                      <>
                        {href ? (
                          <Link
                            className="dashboard-state-badge dashboard-model-link"
                            to={href}
                            title={t("features.openValueVValue", {
                              value0: String(row.modelName ?? "recorded model"),
                              value1: String(row.modelVersion ?? ""),
                            })}
                          >
                            {t("features.trainedModel")}
                          </Link>
                        ) : (
                          <span className="dashboard-state-badge">
                            {states[String(row.predictionStatus)] ??
                              String(row.predictionStatus ?? t("aiAgent.unavailable"))}
                          </span>
                        )}
                      </>
                      {row.fallbackReason ? (
                        <small>{fallbackText(row.fallbackReason)}</small>
                      ) : null}
                    </td>
                    {showModel ? (
                      <td>
                        {row.modelName
                          ? `${String(row.modelName)} · ${String(row.modelVersion ?? t("aiAgent.unavailable"))}`
                          : t("aiAgent.unavailable")}
                      </td>
                    ) : null}
                    {showTime ? (
                      <td>
                        {typeof row.measuredAt === "string" &&
                        Number.isFinite(Date.parse(row.measuredAt)) ? (
                          <time dateTime={row.measuredAt}>
                            {new Date(row.measuredAt).toLocaleString(i18n.resolvedLanguage)}
                          </time>
                        ) : (
                          t("aiAgent.unavailable")
                        )}
                      </td>
                    ) : null}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : (
        <p>{t("features.noStoredPredictionsForThisSelectionOpenMlWorkspaceTo")}</p>
      )}
    </>
  );
}
