import { useTranslation } from "react-i18next";
import type { TransportContext } from "./positionApi";

export function TransportDetails({ context }: { context: TransportContext | null | undefined }) {
  const { t } = useTranslation();
  if (!context) return null;
  const fields = [
    [t("devices.route"), context.routeShortName ?? context.routeId],
    [t("devices.direction"), context.direction],
    [t("devices.destination"), context.destination],
    [t("vehicles.nextStopId"), context.nextStopId],
    [
      t("devices.scheduleOffset"),
      context.scheduleDeviationSeconds == null ? null : `${context.scheduleDeviationSeconds} s`,
    ],
    [
      t("vehicles.doors"),
      context.doorsOpen == null
        ? null
        : context.doorsOpen
          ? t("devices.open")
          : t("features.closed"),
    ],
    [
      t("devices.acceleration"),
      context.accelerationMs2 == null ? null : `${context.accelerationMs2} m/s²`,
    ],
    [t("vehicles.scheduledStartHelsinki"), context.scheduledStart],
    [t("devices.locationSource"), context.locationSource],
  ];
  return (
    <dl className="transport-details" aria-label={t("vehicles.observedJourneyInformation")}>
      {fields
        .filter(([, value]) => value != null)
        .map(([label, value]) => (
          <div key={label}>
            <dt>{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
    </dl>
  );
}
