import { Trans, useTranslation } from "react-i18next";
import { EntitySelector } from "../../../components/EntitySelector";
import type { EntityOptionLoader } from "../../../components/usePagedEntityOptions";
import { useRowKeys } from "../../../components/useRowKeys";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { WidgetSeries } from "../model/widgetConfigurationRules";

const MAX_SELECTED_DEVICES = 50;
/** Series in addition to the primary one. */
const MAX_COMPARISON_SERIES = 7;

/** Equipment shown in addition to the first bound device. */
export function SelectedEquipmentList({
  draft,
  onChange,
  loadOptions,
}: {
  draft: DashboardWidget;
  onChange: (draft: DashboardWidget) => void;
  loadOptions: EntityOptionLoader;
}) {
  const { t } = useTranslation();
  const deviceId = draft.binding.deviceIds?.[0] ?? "";
  const rows = useRowKeys(Math.max(0, (draft.binding.deviceIds?.length ?? 0) - 1));
  return (
    <div className="dashboard-comparison-series">
      {(draft.binding.deviceIds ?? []).slice(1).map((id, index) => (
        <div key={rows.keys[index]}>
          <EntitySelector
            label={t("features.selectedEquipmentValue", { value0: index + 2 })}
            options={[]}
            loadOptions={loadOptions}
            value={id}
            onChange={(value) =>
              onChange({
                ...draft,
                binding: {
                  ...draft.binding,
                  deviceIds: (draft.binding.deviceIds ?? []).map((prior, i) =>
                    i === index + 1 ? value : prior,
                  ),
                },
              })
            }
          />
          <button
            type="button"
            className="ghost-button"
            onClick={() => {
              rows.removeKey(index);
              onChange({
                ...draft,
                binding: {
                  ...draft.binding,
                  deviceIds: (draft.binding.deviceIds ?? []).filter((_, i) => i !== index + 1),
                },
              });
            }}
          >
            <Trans i18nKey="features.removeEquipment2" values={{ value0: index + 2 }} />
          </button>
        </div>
      ))}
      <button
        type="button"
        className="ghost-button"
        disabled={
          !deviceId ||
          (draft.binding.deviceIds?.length ?? 0) >= MAX_SELECTED_DEVICES ||
          draft.binding.deviceIds?.includes("")
        }
        onClick={() =>
          onChange({
            ...draft,
            binding: {
              ...draft.binding,
              deviceIds: [...(draft.binding.deviceIds ?? []), ""],
            },
          })
        }
      >
        {t("features.addSelectedEquipment")}
      </button>
    </div>
  );
}

/** Equipment whose recorded metric is compared with the first bound device. */
export function ComparisonEquipmentList({
  draft,
  series,
  metricSelected,
  onSeriesChange,
  loadOptions,
}: {
  draft: DashboardWidget;
  series: WidgetSeries[];
  metricSelected: boolean;
  onSeriesChange: (series: WidgetSeries[]) => void;
  loadOptions: EntityOptionLoader;
}) {
  const { t } = useTranslation();
  const rows = useRowKeys(series.length);
  const primary = {
    deviceId: draft.binding.deviceIds?.[0] ?? "",
    metric: String(draft.query.metric ?? ""),
  };
  return (
    <div className="dashboard-comparison-series">
      <small>{t("features.compareTheSameRecordedMetricAcrossEquipmentOnOneColored")}</small>
      {series.map((item, index) => (
        <div key={rows.keys[index]}>
          <EntitySelector
            label={t("features.comparisonEquipmentValue", { value0: index + 1 })}
            options={[]}
            loadOptions={loadOptions}
            value={item.deviceId}
            onChange={(id) =>
              onSeriesChange([
                primary,
                ...series.map((s, i) => (i === index ? { ...s, deviceId: id } : s)),
              ])
            }
          />
          <button
            type="button"
            className="ghost-button"
            onClick={() => {
              rows.removeKey(index);
              onSeriesChange([primary, ...series.filter((_, i) => i !== index)]);
            }}
          >
            <Trans i18nKey="features.removeComparison2" values={{ value0: index + 1 }} />
          </button>
        </div>
      ))}
      <button
        type="button"
        className="ghost-button"
        disabled={series.length >= MAX_COMPARISON_SERIES || !metricSelected}
        onClick={() =>
          onSeriesChange([primary, ...series, { deviceId: "", metric: primary.metric }])
        }
      >
        {t("features.addComparisonEquipment")}
      </button>
    </div>
  );
}
