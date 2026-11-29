import { useTranslation } from "react-i18next";
import type { TransportContext } from "./positionApi";

export function TransportDetails({ context }: { context: TransportContext | null | undefined }) {
  const { t } = useTranslation();
  if (!context) return null;
  const fields = [
    ["Route", context.routeShortName ?? context.routeId],
    ["Direction", context.direction],
    ["Destination", context.destination],
    [t("vehicles.nextStopId"), context.nextStopId],
    [
      t("devices.scheduleOffset"),
      context.scheduleDeviationSeconds == null ? null : `${context.scheduleDeviationSeconds} s`,
    ],
    ["Doors", context.doorsOpen == null ? null : context.doorsOpen ? "Open" : "Closed"],
    ["Acceleration", context.accelerationMs2 == null ? null : `${context.accelerationMs2} m/s²`],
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
