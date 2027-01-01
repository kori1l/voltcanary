import { EvidenceCoverage } from "../../../dashboards/dashboardEvidenceContract";
import i18n from "../../../i18n";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
const n = (value: unknown) =>
  typeof value === "number" && Number.isFinite(value)
    ? value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 3 })
    : t("aiAgent.unknown");
export function DashboardOperationalEvidence({
  widget,
  data,
}: {
  widget: DashboardWidget;
  data: Record<string, unknown>;
}) {
  const { t } = useTranslation();
  const operations = Array.isArray(data.operations)
    ? (data.operations as Record<string, unknown>[])
    : [];
  const devices = Array.isArray(data.devices) ? (data.devices as Record<string, unknown>[]) : [];
  if (widget.presentation.compactOperations === true && operations.length) {
    const cycles = operations.reduce(
        (sum, item) => sum + (typeof item.completedCycles === "number" ? item.completedCycles : 0),
        0,
      ),
      observed = operations.reduce(
        (sum, item) => sum + Number((item.uptime as Record<string, unknown>)?.observedSeconds ?? 0),
        0,
      ),
      downtime = operations.reduce(
        (sum, item) => sum + Number((item.uptime as Record<string, unknown>)?.downtimeSeconds ?? 0),
        0,
      );
    return (
      <>
        <dl className="dashboard-kpis">
          <div>
            <dt>{t("features.confirmedCycles")}</dt>
            <dd>{n(cycles)}</dd>
          </div>
          <div>
            <dt>{t("features.equipmentDowntime")}</dt>
            <dd>
              <Trans i18nKey="features.h2" values={{ value0: n(downtime / 3600) }} />
            </dd>
          </div>
          <div>
            <dt>{t("features.activityDuringObservedTime")}</dt>
            <dd>
              {observed > 0
                ? n(((observed - downtime) / observed) * 100) + "%"
                : t("aiAgent.unknown")}
            </dd>
          </div>
        </dl>
        {operations.some(
          (item) =>
            (item.uptime as Record<string, unknown>)?.coverage !== EvidenceCoverage.COMPLETE,
        ) ? (
          <span className="dashboard-state-badge">{t("features.partialOrUnknownObservation")}</span>
        ) : null}
        {operations.some((item) => item.cycleCoverage !== EvidenceCoverage.COMPLETE) ? (
          <span className="dashboard-state-badge">{t("features.partialOrUnknownCycleEnergy")}</span>
        ) : null}
        <small>{t("common.observedDeviceCount", { count: operations.length })}</small>
      </>
    );
  }
  return (
    <>
      {operations.map((item) => {
        const uptime = (item.uptime ?? {}) as Record<string, unknown>;
        return (
          <section key={String(item.deviceId)}>
            {widget.presentation.showLegend === true ? (
              <strong>
                {String(
                  devices.find((d) => d.id === item.deviceId)?.name ?? t("features.equipment"),
                )}
              </strong>
            ) : null}
            <dl className="dashboard-kpis">
              <div>
                <dt>{t("features.energyPerQualifiedCycle")}</dt>
                <dd>
                  <Trans i18nKey="features.kwh4" values={{ value0: n(item.energyPerCycleKWh) }} />
                </dd>
              </div>
              <div>
                <dt>{t("features.confirmedCompletedCycles")}</dt>
                <dd>{n(item.completedCycles)}</dd>
              </div>
              <div>
                <dt>{t("features.observedUptime")}</dt>
                <dd>
                  {typeof uptime.uptimeRatio === "number"
                    ? n(uptime.uptimeRatio * 100) + "%"
                    : t("aiAgent.unknown")}
                </dd>
              </div>
            </dl>
            {uptime.coverage !== EvidenceCoverage.COMPLETE ? (
              <span className="dashboard-state-badge">
                <Trans
                  i18nKey="features.observation2"
                  values={{ value0: String(uptime.coverage ?? "UNKNOWN") }}
                />
              </span>
            ) : null}
            {item.cycleCoverage !== EvidenceCoverage.COMPLETE ? (
              <span className="dashboard-state-badge">
                <Trans
                  i18nKey="features.cycleEnergy2"
                  values={{ value0: String(item.cycleCoverage ?? "UNKNOWN") }}
                />
              </span>
            ) : null}
            {widget.presentation.showCalculation === true ? (
              <p>
                <Trans
                  i18nKey="features.qualifiedAbortedIncompleteObservedDenominatorSConfirmedDowntimeS"
                  values={{
                    value0: n(item.qualifiedCycles),
                    value1: n(item.abortedCycles),
                    value2: n(item.incompleteCycles),
                    value3: n(uptime.observedSeconds),
                    value4: n(uptime.downtimeSeconds),
                    value5: n(uptime.plannedSeconds),
                  }}
                />
              </p>
            ) : null}
          </section>
        );
      })}
      {!operations.length ? (
        <span className="dashboard-state-badge">{t("features.noConfirmedOperationalFacts")}</span>
      ) : null}
    </>
  );
}
