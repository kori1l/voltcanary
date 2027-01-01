import { EvidenceCoverage } from "../../../dashboards/dashboardEvidenceContract";
import i18n from "../../../i18n";
import { useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
export function DashboardCostEvidence({
  widget,
  data,
}: {
  widget: DashboardWidget;
  data: Record<string, unknown>;
}) {
  const { t } = useTranslation();
  const estimate = (data.estimate ?? {}) as Record<string, unknown>;
  const amount =
    typeof estimate.amount === "number" && Number.isFinite(estimate.amount)
      ? estimate.amount.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 3 })
      : t("aiAgent.unavailable");
  return (
    <>
      <p className="dashboard-primary-value">
        {amount} <span>{String(estimate.currency ?? "")}</span>
      </p>
      <span className="dashboard-state-badge">{t("features.estimate")}</span>
      {estimate.coverage !== EvidenceCoverage.COMPLETE ? (
        <span className="dashboard-state-badge">{String(estimate.coverage ?? "UNKNOWN")}</span>
      ) : null}
      {widget.presentation.showCalculation === true ? (
        <p>{t("features.qualifiedEnergyVersionedFlatTariffFixedFeesAndExchangeConversion")}</p>
      ) : null}
    </>
  );
}
