import { MonitoringReviewStatus, type MonitoringReview } from "./monitoringApi";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleMap } from "./VehicleMap";
import type { VehicleZone } from "./monitoringModel";

const describe = (zone: VehicleZone) =>
  `${zone.name}: ${zone.latitude}, ${zone.longitude} · ${zone.radiusMetres} m`;
export function MonitoringReviewPreview({ review }: { review: MonitoringReview }) {
  const { t } = useTranslation();
  const before = review.before,
    after = review.after;
  return (
    <section className="form-stack" aria-label={t("vehicles.monitoringChanges")}>
      <h3>{t("vehicles.reviewMonitoringChanges")}</h3>
      <p>
        <Trans
          i18nKey="vehicles.speedLimitKmHTripIdleThresholdMin"
          values={{
            value0: before.speedLimitKmh,
            value1: after.speedLimitKmh,
            value2: before.idleMinutes,
            value3: after.idleMinutes,
          }}
        />
      </p>
      <ul>
        {after.zones.map((zone) => {
          const old = before.zones.find((item) => item.id === zone.id);
          return (
            <li key={zone.id}>
              {!old
                ? t("features.add")
                : JSON.stringify(old) === JSON.stringify(zone)
                  ? t("vehicles.keep")
                  : t("vehicles.change")}
              : {old && JSON.stringify(old) !== JSON.stringify(zone) ? `${describe(old)} → ` : ""}
              {describe(zone)}
            </li>
          );
        })}
        {before.zones
          .filter((zone) => !after.zones.some((item) => item.id === zone.id))
          .map((zone) => (
            <li key={zone.id}>
              {t("vehicles.remove")} {describe(zone)}
            </li>
          ))}
      </ul>
      {before.zones.length ? (
        <details>
          <summary>{t("vehicles.currentZones")}</summary>
          <VehicleMap evidence={null} zones={before.zones} zoneEditing showDetails={false} />
        </details>
      ) : null}
      {after.zones.length ? (
        <div>
          <p>{t("vehicles.proposedZones")}</p>
          <VehicleMap evidence={null} zones={after.zones} zoneEditing showDetails={false} />
        </div>
      ) : null}
      <p>
        <Trans
          i18nKey="vehicles.revisionTheseSettingsDoNotActivateBackgroundAlertsOr"
          values={{
            value0: review.baseRevision,
            value1:
              review.status === MonitoringReviewStatus.SUCCEEDED
                ? t("vehicles.savedRevisionValue", { value0: review.appliedRevision })
                : t("vehicles.reviewExpiresValue", {
                    value0: new Date(review.expiresAt).toLocaleString(i18n.resolvedLanguage),
                  }),
          }}
        />
      </p>
    </section>
  );
}
