import { useTranslation } from "react-i18next";
import { formatNumber } from "./deviceDetailsFormatting";
export function DeviceMetricCard({
  label,
  value,
  unit = "",
  valueText,
  emphasis = false,
}: {
  label: string;
  value?: number;
  unit?: string;
  valueText?: string;
  emphasis?: boolean;
}) {
  const { t } = useTranslation();
  return (
    <article className={`metric-card${emphasis ? " metric-card-emphasis" : ""}`}>
      <span>{label}</span>
      <strong>
        {valueText ??
          (value === undefined
            ? t("devices.noData")
            : `${formatNumber(value)}${unit ? ` ${unit}` : ""}`)}
      </strong>
    </article>
  );
}
