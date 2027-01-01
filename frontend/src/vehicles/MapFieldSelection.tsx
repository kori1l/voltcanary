import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { getTelemetryFields } from "../telemetry/telemetryFieldsApi";
const MAX_INSPECTED_DEVICES = 20;
const defaults = [
  "transport.routeShortName",
  "transport.direction",
  "transport.destination",
  "transport.nextStopId",
  "transport.scheduleDeviationSeconds",
  "transport.doorsOpen",
  "transport.accelerationMs2",
  "transport.scheduledStart",
  "transport.locationSource",
];
export function MapFieldSelection({
  deviceIds,
  selected,
  onChange,
}: {
  deviceIds: string[];
  selected?: string[];
  onChange: (fields: string[] | undefined) => void;
}) {
  const { t } = useTranslation();
  const [fields, setFields] = useState<{ key: string; label: string; display: boolean }[]>([]),
    [error, setError] = useState("");
  const ids = JSON.stringify(deviceIds.slice(0, MAX_INSPECTED_DEVICES));
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    setError("");
    void Promise.all(
      (JSON.parse(ids) as string[]).map((id) =>
        getTelemetryFields(id, undefined, controller.signal),
      ),
    )
      .then((values) => {
        if (active)
          setFields([...new Map(values.flat().map((field) => [field.key, field])).values()]);
      })
      .catch((failure) => {
        if (active) setError(String(failure));
      });
    return () => {
      active = false;
      controller.abort();
    };
  }, [ids]);
  const options = [
    ...new Map(
      [
        ...fields,
        ...(selected ?? [])
          .filter((key) => !fields.some((field) => field.key === key))
          .map((key) => ({
            key,
            label: t("vehicles.valueNoCurrentValue", { value0: key }),
            display: false,
          })),
      ].map((field) => [field.key, field]),
    ).values(),
  ];
  const defaultSelection = fields
    .filter(
      (field) =>
        field.display && (!field.key.startsWith("transport.") || defaults.includes(field.key)),
    )
    .map((field) => field.key);
  return (
    <fieldset>
      <legend>{t("vehicles.vehicleFieldsDisplayedOnThisMap")}</legend>
      <small>{t("vehicles.displayOnlyStorageIsConfiguredInTheSourceTemplate")}</small>
      {error ? <p role="status">{error}</p> : null}
      <label>
        <input
          type="checkbox"
          checked={selected === undefined}
          onChange={(event) => onChange(event.target.checked ? undefined : defaultSelection)}
        />{" "}
        {t("vehicles.useSourceDisplayDefaults")}
      </label>
      {options.map((field) => (
        <label key={field.key}>
          <input
            type="checkbox"
            checked={(selected ?? defaultSelection).includes(field.key)}
            onChange={(event) => {
              const prior = selected ?? defaultSelection;
              onChange(
                event.target.checked
                  ? [...prior, field.key]
                  : prior.filter((key) => key !== field.key),
              );
            }}
          />
          {field.label}
        </label>
      ))}
      {!options.length && !error ? (
        <p>{t("vehicles.fieldsAppearAfterADeviceReceivesTelemetry")}</p>
      ) : null}
      <button type="button" className="ghost-button" onClick={() => onChange([])}>
        {t("vehicles.hideAllFields")}
      </button>
    </fieldset>
  );
}
