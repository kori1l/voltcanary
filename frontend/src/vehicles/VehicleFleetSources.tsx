import { DashboardScopeMode } from "../dashboards/dashboardScopeContract";
import { useRowKeys } from "../components/useRowKeys";
import { Trans, useTranslation } from "react-i18next";
import { EntitySelector } from "../components/EntitySelector";
import { VehicleSourceSelector } from "./VehicleSourceSelector";
import type { DashboardWidget } from "../dashboards/dashboardsApi";

export function VehicleFleetSources({
  draft,
  onChange,
  loadOptions,
}: {
  draft: DashboardWidget;
  onChange: (value: DashboardWidget) => void;
  loadOptions: Parameters<typeof EntitySelector>[0]["loadOptions"];
}) {
  const { t } = useTranslation();
  const ids = draft.binding.deviceIds ?? [];
  const rows = useRowKeys(ids.length);
  const sources = (draft.query.vehicleSources ?? {}) as Record<string, string>;
  const update = (nextIds: string[], nextSources: Record<string, string>) =>
    onChange({
      ...draft,
      binding: { ...draft.binding, mode: DashboardScopeMode.FIXED, deviceIds: nextIds },
      query: { ...draft.query, sourceId: undefined, vehicleSources: nextSources },
    });
  return (
    <div>
      <p>{t("vehicles.oneMapForUpTo20VehiclesSelectAGps")}</p>
      {ids.map((id, index) => (
        <div key={rows.keys[index]} className="action-row">
          <EntitySelector
            label={t("vehicles.vehicleValue", { value0: index + 1 })}
            options={[]}
            loadOptions={loadOptions}
            value={id}
            onChange={(next) => {
              const values = { ...sources };
              delete values[id];
              if (next) values[next] = "";
              update(
                ids.map((value, i) => (i === index ? next : value)),
                values,
              );
            }}
          />
          <VehicleSourceSelector
            deviceId={id}
            value={sources[id] ?? ""}
            onChange={(source) => update(ids, { ...sources, [id]: source })}
          />
          <button
            type="button"
            className="ghost-button"
            disabled={ids.length === 1}
            onClick={() => {
              const values = { ...sources };
              delete values[id];
              rows.removeKey(index);
              update(
                ids.filter((_, i) => i !== index),
                values,
              );
            }}
          >
            <Trans i18nKey="vehicles.removeVehicle2" values={{ value0: index + 1 }} />
          </button>
        </div>
      ))}
      <button
        type="button"
        className="ghost-button"
        disabled={ids.length >= 20 || ids.includes("")}
        onClick={() => update([...ids, ""], sources)}
      >
        {t("vehicles.addVehicleToMap")}
      </button>
    </div>
  );
}
