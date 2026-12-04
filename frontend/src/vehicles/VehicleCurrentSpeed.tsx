import { PositionFreshness } from "./positionFreshnessContract";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import type { LatestPosition } from "./positionApi";

export function VehicleCurrentSpeed({
  latest,
  unavailable = false,
}: {
  latest: LatestPosition | undefined;
  unavailable?: boolean;
}) {
  const { t } = useTranslation();
  const speed = latest?.position?.speedKmh;
  if (unavailable || latest?.freshness !== PositionFreshness.FRESH || speed == null)
    return <span>{t("vehicles.currentSpeedUnavailable")}</span>;
  return (
    <span>
      <Trans
        i18nKey="vehicles.speedKmH"
        values={{
          value0: speed.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 1 }),
        }}
      />
    </span>
  );
}
