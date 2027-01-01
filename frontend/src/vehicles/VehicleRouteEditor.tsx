import { useRowKeys } from "../components/useRowKeys";
import { Trans, useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { routeDraft, updateRouteYaml, type VehicleRouteDraft } from "./vehicleRouteYaml";
const fieldNames = {
  latitude: "features.latitude",
  longitude: "features.longitude",
  stopSeconds: "vehicles.stopSeconds",
  initialFuelPercent: "vehicles.initialFuel",
  initialOdometerKm: "vehicles.initialOdometerKm",
  fuelTankLitres: "vehicles.fuelTankLitres",
  consumptionLitresPer100Km: "vehicles.consumptionLitresPer100Km",
} as const;
/** Limits of the simulator configuration. */
const MAX_WAYPOINTS = 100;
const COORDINATE_STEP_DEGREES = 0.00001;
const waypointLimits = {
  latitude: { min: -90, max: 90, step: COORDINATE_STEP_DEGREES },
  longitude: { min: -180, max: 180, step: COORDINATE_STEP_DEGREES },
  stopSeconds: { min: 0, max: 3600, step: 1 },
};
const metricLimits = {
  initialFuelPercent: { min: 0, max: 100 },
  initialOdometerKm: { min: 0, max: 10_000_000 },
  fuelTankLitres: { min: 1, max: 1000 },
  consumptionLitresPer100Km: { min: 0, max: 100 },
};
const cityLoop = [
  { latitude: 44.8125, longitude: 20.4612, stopSeconds: 0 },
  { latitude: 44.8135, longitude: 20.4638, stopSeconds: 30 },
  { latitude: 44.8119, longitude: 20.466, stopSeconds: 0 },
  { latitude: 44.8097, longitude: 20.4634, stopSeconds: 60 },
  { latitude: 44.8108, longitude: 20.4602, stopSeconds: 0 },
];
export function VehicleRouteEditor({
  yaml,
  onChange,
}: {
  yaml: string;
  onChange: (value: string) => void;
}) {
  const { t } = useTranslation();
  const [error, setError] = useState<string | null>(null);
  const parsed = useMemo(() => {
    try {
      return { draft: routeDraft(yaml), error: null };
    } catch (err) {
      return {
        draft: null,
        error: err instanceof Error ? err.message : t("vehicles.invalidRouteYaml"),
      };
    }
  }, [yaml, t]);
  const draft = parsed.draft;
  const rows = useRowKeys(draft?.waypoints.length ?? 0);
  function update(patch: Partial<VehicleRouteDraft>) {
    if (!draft) return;
    try {
      onChange(updateRouteYaml(yaml, { ...draft, ...patch }));
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : t("vehicles.routeUpdateFailed"));
    }
  }
  if (!draft) return <p role="alert">{parsed.error}</p>;
  return (
    <div className="sim-form-section">
      <h3>{t("vehicles.routeVehicleSimulation")}</h3>
      <p>
        <Trans
          i18nKey="vehicles.changesAreADraftValidateSaveAndRestartExplicitly2"
          values={{
            value0: draft.waypoints.length
              ? t("vehicles.customClosedRoute")
              : t("vehicles.builtInCityLoop"),
          }}
        />
      </p>
      {error ? <p role="alert">{error}</p> : null}
      <div className="action-row">
        <button
          type="button"
          className="ghost-button"
          onClick={() => update({ waypoints: cityLoop })}
        >
          {t("vehicles.useCityRouteWithStops")}
        </button>
        <button type="button" className="ghost-button" onClick={() => update({ waypoints: [] })}>
          {t("vehicles.useBuiltInRoute")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={draft.waypoints.length >= MAX_WAYPOINTS}
          onClick={() =>
            update({
              waypoints: [
                ...draft.waypoints,
                { latitude: 44.8125, longitude: 20.4612, stopSeconds: 0 },
              ],
            })
          }
        >
          {t("vehicles.addWaypoint")}
        </button>
      </div>
      {draft.waypoints.map((point, i) => (
        <div className="vehicle-movement-controls" key={rows.keys[i]}>
          <span>
            <Trans i18nKey="vehicles.point2" values={{ value0: i + 1 }} />
          </span>
          {(["latitude", "longitude", "stopSeconds"] as const).map((field) => (
            <label key={field}>
              {t(fieldNames[field])}
              <input
                type="number"
                {...waypointLimits[field]}
                value={point[field]}
                onChange={(event) =>
                  update({
                    waypoints: draft.waypoints.map((item, index) =>
                      index === i ? { ...item, [field]: Number(event.target.value) } : item,
                    ),
                  })
                }
              />
            </label>
          ))}
          <button
            type="button"
            className="ghost-button"
            onClick={() => {
              rows.removeKey(i);
              update({ waypoints: draft.waypoints.filter((_, index) => index !== i) });
            }}
          >
            {t("vehicles.removePoint")}
          </button>
        </div>
      ))}
      <label>
        <input
          type="checkbox"
          checked={draft.vehicleMetrics}
          onChange={(event) => update({ vehicleMetrics: event.target.checked })}
        />{" "}
        {t("vehicles.generateIgnitionFuelAndOdometer")}
      </label>
      {draft.vehicleMetrics ? (
        <>
          <p>{t("vehicles.syntheticVehicleValuesOdometerRestartsFromItsConfiguredInitialValue")}</p>
          <div className="vehicle-movement-controls">
            {(
              [
                "initialFuelPercent",
                "initialOdometerKm",
                "fuelTankLitres",
                "consumptionLitresPer100Km",
              ] as const
            ).map((field) => (
              <label key={field}>
                {t(fieldNames[field])}
                <input
                  type="number"
                  {...metricLimits[field]}
                  value={draft[field]}
                  onChange={(event) => update({ [field]: Number(event.target.value) })}
                />
              </label>
            ))}
          </div>
        </>
      ) : null}
    </div>
  );
}
