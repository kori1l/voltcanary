import { WidgetType } from "../../../dashboards/dashboardQueriesApi";
import { EnergyMethod } from "../../../dashboards/energyMeterContract";
import {
  EvidenceCoverage,
  UNASSIGNED_LOCATION_ID,
} from "../../../dashboards/dashboardEvidenceContract";
import i18n from "../../../i18n";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
type Row = Record<string, unknown>;
const record = (value: unknown): Row =>
  value && typeof value === "object" && !Array.isArray(value) ? (value as Row) : {};
const rows = (value: unknown): Row[] => (Array.isArray(value) ? value.map(record) : []);
const number = (value: unknown) =>
  typeof value === "number" && Number.isFinite(value)
    ? value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 3 })
    : t("aiAgent.unavailable");
const percent = (value: unknown) =>
  typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= 1
    ? `${(value * 100).toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 1 })}%`
    : t("aiAgent.unavailable");

export function DashboardEnergyEvidence({ widget, data }: { widget: DashboardWidget; data: Row }) {
  const { t } = useTranslation();
  const energy = record(data.energy),
    baseline = record(data.baselineEnergy),
    comparison = record(data.comparison);
  const methods = [
    ...new Set(
      rows(energy.devices).flatMap((device) => rows(device.epochs).map((epoch) => epoch.method)),
    ),
  ];
  const locations = new Map(rows(data.locations).map((location) => [location.id, location.name]));
  const limit = Math.min(50, Math.max(1, Number(widget.query?.rows) || 20)),
    offset = Math.max(0, Number(widget.query?.offset) || 0);
  function ranking(title: string, entries: Row[], peak = false) {
    return (
      <section>
        <h4>{title}</h4>
        <p>
          <Trans
            i18nKey="features.showingOfAuthorizedEntriesTotalsUseTheFullEvaluated"
            values={{
              value0: Math.min(limit, Math.max(0, entries.length - offset)),
              value1: entries.length,
            }}
          />
        </p>
        {entries.length ? (
          <div className="dashboard-table-scroll" role="region" aria-label={title} tabIndex={0}>
            <table>
              <thead>
                <tr>
                  <th>{t("features.equipment")}</th>
                  <th>{peak ? t("features.recordedPeakW") : t("features.coveredEnergyKwh")}</th>
                  <th>{t("features.coverage")}</th>
                  {peak ? <th>{t("features.measured")}</th> : null}
                </tr>
              </thead>
              <tbody>
                {entries.slice(offset, offset + limit).map((entry, index) => (
                  <tr key={String(entry.deviceId ?? index)}>
                    <td>{String(entry.deviceName ?? t("features.recordedEquipment"))}</td>
                    <td>{number(entry[peak ? "maximumPowerW" : "energyKWh"])}</td>
                    <td>
                      {String(entry.coverage ?? "UNKNOWN")} · {percent(entry.coverageFraction)}
                    </td>
                    {peak ? (
                      <td>
                        {typeof entry.maximumPowerAt === "string"
                          ? entry.maximumPowerAt
                          : t("aiAgent.unavailable")}
                      </td>
                    ) : null}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <p>{t("features.noQualifiedRecordedEntriesInThisPeriod")}</p>
        )}
      </section>
    );
  }
  return (
    <>
      <p className="dashboard-primary-value">
        <Trans
          i18nKey="features.kwh3"
          values={{ value0: number(energy.energyKWh) }}
          components={{ part0: <span /> }}
        />
      </p>
      {widget.presentation?.showCalculation === true ? (
        <p>
          <Trans
            i18nKey="features.coverage5"
            values={{
              value0: energy.estimate
                ? t("features.estimateFromTheSavedMethodAndDeclaredInterpolation")
                : t("features.counterDerivedConsumption"),
              value1: String(energy.coverage ?? "UNKNOWN"),
            }}
          />
        </p>
      ) : null}
      {energy.coverage !== EvidenceCoverage.COMPLETE ? (
        <span className="dashboard-state-badge">
          <Trans
            i18nKey="features.coverage6"
            values={{
              value0: String(energy.coverage ?? "UNKNOWN"),
              value1: percent(energy.coverageFraction),
            }}
          />
        </span>
      ) : null}
      {energy.estimate ? (
        <span className="dashboard-state-badge">{t("features.estimate")}</span>
      ) : null}
      {widget.presentation?.showLegend === true ? (
        <dl className="dashboard-kpis">
          <div>
            <dt>{t("features.meterTimeCoverage")}</dt>
            <dd>{percent(energy.coverageFraction)}</dd>
          </div>
          <div>
            <dt>{t("features.equipmentWithEnergyEvidence")}</dt>
            <dd>
              {number(energy.devicesWithEvidence)} / {number(energy.evaluatedDevices)}
            </dd>
          </div>
        </dl>
      ) : null}
      {widget.presentation?.showCalculation === true ? (
        <>
          <p>
            <Trans
              i18nKey="features.savedMethodsRawConsumptionIncludesMaintenance"
              values={{
                value0:
                  methods
                    .map((method) =>
                      method === EnergyMethod.COUNTER_DELTA
                        ? t("features.counterDifference")
                        : method === EnergyMethod.POWER_INTEGRAL
                          ? t("features.powerOverElapsedTime")
                          : t("features.recordedMethod"),
                    )
                    .join(", ") || t("aiAgent.unavailable"),
              }}
            />
          </p>
          <p>{t("features.gapsResetsMissingBoundariesAndUnconfiguredMetersStayOutsideCovered")}</p>
        </>
      ) : null}
      {widget.presentation?.showComparison === true && data.baselineEnergy ? (
        <p>
          <Trans
            i18nKey="features.changeInCoveredEnergyKwhPreviousPeriodCoverage"
            values={{
              value0: number(comparison.difference),
              value1:
                comparison.percent === null
                  ? t("features.percentageUnavailableZeroOrUnavailableBaseline")
                  : `${number(comparison.percent)}%`,
              value2: percent(baseline.coverageFraction),
              value3: String(baseline.coverage ?? "UNKNOWN"),
              value4: baseline.estimate ? t("features.estimate2") : "",
            }}
          />
        </p>
      ) : null}
      {widget.type === WidgetType.PEAK_AND_RANKING ? (
        <>
          {ranking(t("features.energyRanking"), rows(energy.energyRanking))}
          {ranking(t("features.recordedEquipmentPeakRanking"), rows(energy.peakRanking), true)}
          <p>{t("features.peaksBelongToIndividualEquipmentAtRecordedTimesTheyAre")}</p>
        </>
      ) : null}
      {widget.presentation?.showDetails === true && rows(energy.locations).length ? (
        <details>
          <summary>{t("features.energyByLocation")}</summary>
          <div
            className="dashboard-table-scroll"
            role="region"
            aria-label={t("features.energyByLocation")}
            tabIndex={0}
          >
            <table>
              <thead>
                <tr>
                  <th>{t("devices.location")}</th>
                  <th>{t("features.coveredEnergyKwh")}</th>
                  <th>{t("features.meterTimeCoverage")}</th>
                </tr>
              </thead>
              <tbody>
                {rows(energy.locations).map((location) => (
                  <tr key={String(location.locationId)}>
                    <td>
                      {location.locationId === UNASSIGNED_LOCATION_ID
                        ? t("devices.unassigned")
                        : String(
                            locations.get(location.locationId) ?? t("features.recordedLocation"),
                          )}
                    </td>
                    <td>{number(location.energyKWh)}</td>
                    <td>
                      {String(location.coverage ?? "UNKNOWN")} ·{" "}
                      {percent(location.coverageFraction)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </details>
      ) : null}
      {widget.presentation?.showCalculation === true ? (
        <small>
          {t("features.physicalMeterIndependenceComesFromReviewedRegistryMetadataKnownDuplicate")}
        </small>
      ) : null}
    </>
  );
}
