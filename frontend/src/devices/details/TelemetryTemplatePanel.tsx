import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { getDevice, type DataSource } from "../devicesApi";
import {
  assignTelemetryTemplate,
  listTelemetryTemplates,
  saveTelemetryTemplate,
  type FieldRule,
  type TelemetryTemplate,
} from "../telemetryTemplatesApi";
import { getTelemetryFields } from "../../telemetry/telemetryFieldsApi";

const hslFields: [string, string, FieldRule["type"], string][] = [
  ["latitude", "Latitude", "number", "deg"],
  ["longitude", "Longitude", "number", "deg"],
  ["speedKmh", "Speed", "number", "km/h"],
  ["headingDeg", "Heading", "number", "deg"],
  ["transport.routeId", "Route ID", "string", ""],
  ["transport.routeShortName", "Route", "string", ""],
  ["transport.direction", "Direction", "number", ""],
  ["transport.destination", "Destination", "string", ""],
  ["transport.nextStopId", "Next stop", "string", ""],
  ["transport.scheduleDeviationSeconds", "Schedule offset", "number", "s"],
  ["transport.doorsOpen", "Doors open", "boolean", ""],
  ["transport.accelerationMs2", "Acceleration", "number", "m/s²"],
  ["transport.scheduledStart", "Scheduled start", "string", ""],
  ["transport.locationSource", "Location source", "string", ""],
];
export function hslFieldRules(): FieldRule[] {
  return hslFields.map(([path, label, type, unit]) => ({
    path,
    key: path,
    label,
    type,
    unit,
    store: true,
    display: !["latitude", "longitude", "transport.routeId", "transport.locationSource"].includes(
      path,
    ),
  }));
}
export function TelemetryTemplatePanel({
  sources,
  onAssigned,
}: {
  sources: DataSource[];
  onAssigned: () => Promise<unknown>;
}) {
  const { t } = useTranslation();
  const [templates, setTemplates] = useState<TelemetryTemplate[]>([]),
    [sourceId, setSourceId] = useState(""),
    [draft, setDraft] = useState<Partial<TelemetryTemplate>>({ name: "", policy: { fields: [] } });
  const [busy, setBusy] = useState(false),
    [message, setMessage] = useState(""),
    [deviceType, setDeviceType] = useState("");
  const source = sources.find((item) => item.id === sourceId) ?? sources[0];
  useEffect(() => {
    let active = true;
    void listTelemetryTemplates()
      .then((items) => {
        if (active) setTemplates(items);
      })
      .catch((error) => {
        if (active) setMessage(String(error));
      });
    return () => {
      active = false;
    };
  }, []);
  useEffect(() => {
    let active = true;
    if (source)
      void getDevice(source.deviceId)
        .then((device) => {
          if (active) setDeviceType(device.type);
        })
        .catch((error) => {
          if (active) setMessage(String(error));
        });
    return () => {
      active = false;
    };
  }, [source?.deviceId]);
  const fields = draft.policy?.fields ?? [];
  const assigned = String(source?.mapping?.telemetryTemplateId ?? "");
  async function act(action: () => Promise<unknown>) {
    setBusy(true);
    setMessage("");
    try {
      await action();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  }
  function change(index: number, patch: Partial<FieldRule>) {
    setDraft((prior) => ({
      ...prior,
      policy: {
        fields: fields.map((field, i) => {
          if (
            patch.store != null &&
            ["latitude", "longitude"].includes(fields[index].key) &&
            ["latitude", "longitude"].includes(field.key)
          )
            return { ...field, store: patch.store };
          return i === index ? { ...field, ...patch } : field;
        }),
      },
    }));
  }
  return (
    <section className="panel telemetry-template-panel">
      <h2>{t("devices.telemetryFieldTemplates")}</h2>
      <p>{t("devices.chooseFieldsToStoreInFutureReadingsTemplatesAreShared")}</p>
      {message ? <p role="status">{message}</p> : null}
      <div className="form-grid">
        <label>
          {t("devices.source")}{" "}
          <select value={source?.id ?? ""} onChange={(event) => setSourceId(event.target.value)}>
            {sources.map((item) => (
              <option key={item.id} value={item.id}>
                {item.externalId}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("devices.assignedTemplate")}{" "}
          <select
            disabled={!source || busy}
            value={assigned}
            onChange={(event) =>
              void act(async () => {
                await assignTelemetryTemplate(event.target.value || null, [
                  { deviceId: source!.deviceId, sourceId: source!.id },
                ]);
                await onAssigned();
                setMessage(t("devices.sourceAssignmentSavedNewReadingsUseItAfterPropagation"));
              })
            }
          >
            <option value="">{t("devices.legacyCollectionNoTemplate")}</option>
            {templates.map((item) => (
              <option key={item.id} value={item.id}>
                <Trans i18nKey="devices.v" values={{ value0: item.name, value1: item.version }} />
              </option>
            ))}
          </select>
        </label>
      </div>
      <div className="action-row">
        <label>
          {t("devices.editTemplate")}{" "}
          <select
            value={draft.id ?? ""}
            onChange={(event) =>
              setDraft(
                templates.find((item) => item.id === event.target.value) ?? {
                  name: "",
                  policy: { fields: [] },
                },
              )
            }
          >
            <option value="">{t("devices.newTemplate")}</option>
            {templates.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name}
              </option>
            ))}
          </select>
        </label>
        <button
          className="ghost-button"
          disabled={busy}
          onClick={() =>
            setDraft({
              name: "HSL transport",
              deviceType: deviceType || null,
              policy: { fields: hslFieldRules() },
            })
          }
        >
          {t("devices.useHslFields")}
        </button>
        <button
          className="ghost-button"
          disabled={!source || busy}
          onClick={() =>
            void act(async () => {
              const observed = await getTelemetryFields(source!.deviceId, source!.externalId);
              setDraft({
                name: t("devices.deviceReadings"),
                deviceType: deviceType || null,
                policy: {
                  fields: observed.map((field) => ({
                    path: field.key,
                    key: field.key,
                    label: field.label,
                    type: field.type,
                    unit: field.unit,
                    store: true,
                    display: true,
                  })),
                },
              });
            })
          }
        >
          {t("devices.useObservedFields")}
        </button>
      </div>
      <label>
        {t("devices.templateName")}{" "}
        <input
          value={draft.name ?? ""}
          maxLength={80}
          onChange={(event) => setDraft({ ...draft, name: event.target.value })}
        />
      </label>
      <div className="telemetry-field-table">
        <table>
          <thead>
            <tr>
              <th>{t("devices.jsonFieldPath")}</th>
              <th>{t("devices.metricKey")}</th>
              <th>{t("devices.label")}</th>
              <th>{t("devices.type")}</th>
              <th>{t("devices.unit")}</th>
              <th>{t("devices.store")}</th>
              <th>{t("devices.showByDefault")}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {fields.map((field, index) => (
              <tr key={index}>
                <td>
                  <input
                    aria-label={t("devices.fieldPathValue", { value0: index + 1 })}
                    value={field.path}
                    onChange={(event) => change(index, { path: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    aria-label={t("devices.metricKeyValue", { value0: index + 1 })}
                    value={field.key}
                    onChange={(event) => change(index, { key: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    aria-label={t("devices.fieldLabelValue", { value0: index + 1 })}
                    value={field.label}
                    onChange={(event) => change(index, { label: event.target.value })}
                  />
                </td>
                <td>
                  <select
                    aria-label={t("devices.fieldTypeValue", { value0: index + 1 })}
                    value={field.type}
                    onChange={(event) =>
                      change(index, { type: event.target.value as FieldRule["type"] })
                    }
                  >
                    <option>{t("devices.number")}</option>
                    <option>{t("devices.string")}</option>
                    <option>{t("devices.boolean")}</option>
                  </select>
                </td>
                <td>
                  <input
                    aria-label={t("devices.fieldUnitValue", { value0: index + 1 })}
                    value={field.unit}
                    onChange={(event) => change(index, { unit: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    type="checkbox"
                    aria-label={t("devices.storeValue", { value0: field.label || index + 1 })}
                    checked={field.store}
                    onChange={(event) => change(index, { store: event.target.checked })}
                  />
                </td>
                <td>
                  <input
                    type="checkbox"
                    aria-label={t("devices.displayValue", { value0: field.label || index + 1 })}
                    checked={field.display}
                    disabled={!field.store}
                    onChange={(event) => change(index, { display: event.target.checked })}
                  />
                </td>
                <td>
                  <button
                    className="icon-button"
                    aria-label={t("devices.removeFieldValue", { value0: index + 1 })}
                    onClick={() =>
                      setDraft({
                        ...draft,
                        policy: { fields: fields.filter((_, i) => i !== index) },
                      })
                    }
                  >
                    ×
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <small>{t("devices.pathsAreRelativeToIncomingMetricsEGTransportDestination")}</small>
      <div className="action-row">
        <button
          className="ghost-button"
          disabled={fields.length >= 32 || busy}
          onClick={() =>
            setDraft({
              ...draft,
              policy: {
                fields: [
                  ...fields,
                  {
                    path: "",
                    key: "",
                    label: "",
                    type: "number",
                    unit: "",
                    store: true,
                    display: true,
                  },
                ],
              },
            })
          }
        >
          {t("devices.addField")}
        </button>
        <button
          className="primary-button"
          disabled={busy || !draft.name?.trim()}
          onClick={() =>
            void act(async () => {
              const saved = await saveTelemetryTemplate({
                id: draft.id,
                name: draft.name!,
                deviceType: draft.deviceType ?? (deviceType || null),
                version: draft.version,
                policy: { fields },
              });
              setTemplates(await listTelemetryTemplates());
              setDraft(saved);
              await onAssigned();
              setMessage(t("devices.templateSavedAssignedSourcesUpdated"));
            })
          }
        >
          {t("devices.saveTemplate")}
        </button>
        <button
          className="ghost-button"
          disabled={busy || !draft.id || !deviceType}
          onClick={() =>
            void act(async () => {
              const result = await assignTelemetryTemplate(draft.id!, [], deviceType);
              await onAssigned();
              setMessage(`Assigned to ${result.assigned} existing ${deviceType} sources.`);
            })
          }
        >
          <Trans
            i18nKey="devices.applyToAllSources"
            values={{ value0: deviceType || "same-type" }}
          />
        </button>
      </div>
    </section>
  );
}
