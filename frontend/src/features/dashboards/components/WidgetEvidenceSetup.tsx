import { useTranslation } from "react-i18next";
import { WidgetEvidenceKind } from "../../../dashboards/dashboardEvidenceContract";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { isOneOf } from "../../../shared/valueMembership";
import { EnergyMeterSetup } from "./EnergyMeterSetup";
import { EnergyTariffSetup } from "./EnergyTariffSetup";
import { OperationalFactsSetup } from "./OperationalFactsSetup";

/** Records and confirmations that cost, operations and energy widgets need before they can show data. */
export function WidgetEvidenceSetup({
  resultType,
  draft,
  deviceId,
  onQueryChange,
}: {
  resultType: WidgetManifest["resultType"];
  draft: DashboardWidget;
  deviceId: string;
  onQueryChange: (patch: Record<string, unknown>) => void;
}) {
  const { t } = useTranslation();
  return (
    <>
      {resultType === WidgetEvidenceKind.COST ? (
        <EnergyTariffSetup
          accountId={draft.binding.accountId}
          workspaceId={draft.binding.workspaceId}
        />
      ) : null}
      {resultType === WidgetEvidenceKind.OPERATIONS && deviceId ? (
        <OperationalFactsSetup
          key={deviceId}
          deviceId={deviceId}
          accountId={draft.binding.accountId}
          workspaceId={draft.binding.workspaceId}
        />
      ) : null}
      {isOneOf(resultType, [WidgetEvidenceKind.COST, WidgetEvidenceKind.OPERATIONS]) ? (
        <label>
          <input
            type="checkbox"
            checked={draft.query.independentMetersConfirmed === true}
            onChange={(event) =>
              onQueryChange({ independentMetersConfirmed: event.target.checked })
            }
          />{" "}
          {t("features.iReviewedTheIndependentMeterBoundaryForTheseEnergyCalculations")}
        </label>
      ) : null}
      {isOneOf(resultType, [WidgetEvidenceKind.ENERGY, WidgetEvidenceKind.ENERGY_RANKING]) ? (
        <>
          <label>
            <input
              type="checkbox"
              checked={draft.query.independentMetersConfirmed === true}
              onChange={(event) =>
                onQueryChange({ independentMetersConfirmed: event.target.checked })
              }
            />{" "}
            {t("features.iReviewedThisScopeAndSelectedIndependentPhysicalMeters")}
          </label>
          <p>{t("features.useOneUpstreamMeterOrItsIndependentChildrenDuplicateIdentities")}</p>
          {deviceId ? (
            <EnergyMeterSetup key={deviceId} deviceId={deviceId} />
          ) : (
            <p>{t("features.selectEquipmentToSetUpItsPhysicalMeterReviewEvery")}</p>
          )}
        </>
      ) : null}
    </>
  );
}
