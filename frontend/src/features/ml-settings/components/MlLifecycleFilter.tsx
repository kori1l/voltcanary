import { useTranslation } from "react-i18next";
import {
  MlLifecycleStatusFilter,
  mlLifecycleStatusFilterSchema,
  lifecycleStatusFilters,
} from "../../../analytics/mlLifecycleContract";
import type { MessageKey } from "../../../i18n";

const filterMessageKeys = {
  [MlLifecycleStatusFilter.DEFAULT]: "features.mlFilterDefault",
  [MlLifecycleStatusFilter.ACTIVE]: "features.mlFilterActive",
  [MlLifecycleStatusFilter.FAILED]: "features.mlFilterFailed",
  [MlLifecycleStatusFilter.ARCHIVED]: "features.mlFilterArchived",
  [MlLifecycleStatusFilter.DELETED]: "features.mlFilterDeleted",
  [MlLifecycleStatusFilter.ALL]: "features.mlFilterAll",
} satisfies Record<MlLifecycleStatusFilter, MessageKey>;

export function StatusFilterSelect(props: {
  label: string;
  value: MlLifecycleStatusFilter;
  onChange: (value: MlLifecycleStatusFilter) => Promise<void>;
}) {
  const { t } = useTranslation();
  return (
    <label className="compact-select">
      {props.label}
      <select
        value={props.value}
        onChange={(event) => {
          const selected = mlLifecycleStatusFilterSchema.safeParse(event.target.value);
          if (selected.success) void props.onChange(selected.data);
        }}
      >
        {lifecycleStatusFilters.map((value) => (
          <option key={value} value={value}>
            {t(filterMessageKeys[value])}
          </option>
        ))}
      </select>
    </label>
  );
}
