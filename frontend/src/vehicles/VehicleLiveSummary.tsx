import { Trans, useTranslation } from "react-i18next";
import type { PositionPoint } from "./positionApi";

/** Current coordinates and vehicle readings. */
export function VehicleLiveSummary({
  position,
  observed,
}: {
  position?: PositionPoint | null;
  /** The values come from a real transport feed, not from the simulator. */
  observed: boolean;
}) {
  const { t } = useTranslation();
  return (
    <div className="vehicle-live-summary">
      <p>
        {position
          ? `${position.latitude.toFixed(5)}, ${position.longitude.toFixed(5)}`
          : t("vehicles.waitingForGpsObservations")}
      </p>
      <span>
        <Trans
          i18nKey="vehicles.ignition2"
          values={{
            value0:
              position?.ignition == null
                ? t("devices.noData")
                : position.ignition === 1
                  ? t("vehicles.on")
                  : t("components.off"),
          }}
        />
      </span>
      <span>
        <Trans
          i18nKey="vehicles.fuel2"
          values={{
            value0:
              position?.fuelPercent == null
                ? t("devices.noData")
                : `${position.fuelPercent.toFixed(1)}%`,
          }}
        />
      </span>
      <span>
        <Trans
          i18nKey="vehicles.odometer2"
          values={{
            value0:
              position?.odometerKm == null
                ? t("devices.noData")
                : t("vehicles.km2", { value0: position.odometerKm.toFixed(2) }),
          }}
        />
      </span>
      {observed ? (
        <p>{t("vehicles.realGpsObservationsHelsinkiSourceHslHfpOpenDataFuel")}</p>
      ) : (
        <p>{t("vehicles.vehicleValuesAreSimulatedWhenEnabledInDemoToolsOdometer")}</p>
      )}
    </div>
  );
}
