import { useTranslation } from "react-i18next";
import type { VariableDescriptor } from "../../device-variables/variablesApi";

/** Selects a stored variable of the device in place of a registered metric. */
export function StoredVariableSelector({
  deviceId,
  selected,
  options,
  error,
  onQueryChange,
}: {
  deviceId: string;
  selected?: VariableDescriptor;
  options: VariableDescriptor[];
  error: string;
  onQueryChange: (patch: Record<string, unknown>) => void;
}) {
  const { t } = useTranslation();
  return (
    <label>
      {t("features.storedVariableAndSource")}{" "}
      <select
        value={selected ? selected.variableId + ":" + selected.dataSourceId : ""}
        onChange={(event) => {
          const variable = options.find(
            (item) => item.variableId + ":" + item.dataSourceId === event.target.value,
          );
          onQueryChange(
            variable
              ? {
                  metric: variable.metricToken,
                  unit: variable.unit,
                  series: [
                    {
                      deviceId,
                      metric: variable.metricToken,
                      variableId: variable.variableId,
                      dataSourceId: variable.dataSourceId,
                    },
                  ],
                }
              : { metric: undefined, series: [] },
          );
        }}
      >
        <option value="">{t("features.useARegisteredMetric")}</option>
        {options.map((item) => (
          <option
            key={item.variableId + item.dataSourceId}
            value={item.variableId + ":" + item.dataSourceId}
          >
            {item.label} · {item.sourceId} · {item.unit}
          </option>
        ))}
      </select>
      {error ? <small>{error}</small> : null}
    </label>
  );
}
