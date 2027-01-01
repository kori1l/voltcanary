import { t as translate, type MessageKey } from "../../i18n";
import { useRowKeys } from "../../components/useRowKeys";
import {
  MAX_TELEMETRY_FIELDS,
  TelemetryFieldType,
  telemetryFieldTypeSchema,
} from "../../telemetry/telemetryFieldContract";
import { telemetryFieldTypeLabel } from "../../telemetry/telemetryFieldPresentation";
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

const MAX_TEMPLATE_NAME_LENGTH = 80;
const FIRST_FIELD_ORDINAL = 1;

const hslFields: [string, MessageKey, FieldRule["type"], string][] = [
  ["latitude", "features.latitude", TelemetryFieldType.NUMBER, "deg"],
  ["longitude", "features.longitude", TelemetryFieldType.NUMBER, "deg"],
  ["speedKmh", "devices.speed", TelemetryFieldType.NUMBER, "km/h"],
  ["headingDeg", "devices.heading", TelemetryFieldType.NUMBER, "deg"],
  ["transport.routeId", "devices.routeId", TelemetryFieldType.STRING, ""],
  ["transport.routeShortName", "devices.route", TelemetryFieldType.STRING, ""],
  ["transport.direction", "devices.direction", TelemetryFieldType.NUMBER, ""],
  ["transport.destination", "devices.destination", TelemetryFieldType.STRING, ""],
  ["transport.nextStopId", "devices.nextStop", TelemetryFieldType.STRING, ""],
  ["transport.scheduleDeviationSeconds", "devices.scheduleOffset", TelemetryFieldType.NUMBER, "s"],
  ["transport.doorsOpen", "devices.doorsOpen", TelemetryFieldType.BOOLEAN, ""],
  ["transport.accelerationMs2", "devices.acceleration", TelemetryFieldType.NUMBER, "m/s²"],
  ["transport.scheduledStart", "devices.scheduledStart2", TelemetryFieldType.STRING, ""],
  ["transport.locationSource", "devices.locationSource2", TelemetryFieldType.STRING, ""],
];
export function hslFieldRules(): FieldRule[] {
  return hslFields.map(([path, label, type, unit]) => ({
    path,
    key: path,
    label: translate(label),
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
  const sourceDeviceId = source?.deviceId;
  useEffect(() => {
    let active = true;
    if (sourceDeviceId)
      void getDevice(sourceDeviceId)
        .then((device) => {
          if (active) setDeviceType(device.type);
        })
        .catch((error) => {
          if (active) setMessage(String(error));
        });
    return () => {
      active = false;
    };
  }, [sourceDeviceId]);
  const fields = draft.policy?.fields ?? [];
  const rows = useRowKeys(fields.length);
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
                if (!source) return;
                await assignTelemetryTemplate(event.target.value || null, [
                  { deviceId: source.deviceId, sourceId: source.id },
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
              name: t("devices.hslTransport"),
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
              if (!source) return;
              const observed = await getTelemetryFields(source.deviceId, source.externalId);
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
          maxLength={MAX_TEMPLATE_NAME_LENGTH}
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
              <tr key={rows.keys[index]}>
                <td>
                  <input
                    aria-label={t("devices.fieldPathValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    value={field.path}
                    onChange={(event) => change(index, { path: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    aria-label={t("devices.metricKeyValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    value={field.key}
                    onChange={(event) => change(index, { key: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    aria-label={t("devices.fieldLabelValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    value={field.label}
                    onChange={(event) => change(index, { label: event.target.value })}
                  />
                </td>
                <td>
                  <select
                    aria-label={t("devices.fieldTypeValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    value={field.type}
                    onChange={(event) =>
                      change(index, { type: telemetryFieldTypeSchema.parse(event.target.value) })
                    }
                  >
                    {Object.values(TelemetryFieldType).map((type) => (
                      <option key={type} value={type}>
                        {telemetryFieldTypeLabel(type)}
                      </option>
                    ))}
                  </select>
                </td>
                <td>
                  <input
                    aria-label={t("devices.fieldUnitValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    value={field.unit}
                    onChange={(event) => change(index, { unit: event.target.value })}
                  />
                </td>
                <td>
                  <input
                    type="checkbox"
                    aria-label={t("devices.storeValue", {
                      value0: field.label || index + FIRST_FIELD_ORDINAL,
                    })}
                    checked={field.store}
                    onChange={(event) => change(index, { store: event.target.checked })}
                  />
                </td>
                <td>
                  <input
                    type="checkbox"
                    aria-label={t("devices.displayValue", {
                      value0: field.label || index + FIRST_FIELD_ORDINAL,
                    })}
                    checked={field.display}
                    disabled={!field.store}
                    onChange={(event) => change(index, { display: event.target.checked })}
                  />
                </td>
                <td>
                  <button
                    className="icon-button"
                    aria-label={t("devices.removeFieldValue", {
                      value0: index + FIRST_FIELD_ORDINAL,
                    })}
                    onClick={() => {
                      rows.removeKey(index);
                      setDraft({
                        ...draft,
                        policy: { fields: fields.filter((_, i) => i !== index) },
                      });
                    }}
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
          disabled={fields.length >= MAX_TELEMETRY_FIELDS || busy}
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
                    type: TelemetryFieldType.NUMBER,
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
                name: draft.name ?? "",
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
              if (!draft.id) return;
              const result = await assignTelemetryTemplate(draft.id, [], deviceType);
              await onAssigned();
              setMessage(
                t("devices.assignedToValueExistingValueSources", {
                  value0: result.assigned,
                  value1: deviceType,
                }),
              );
            })
          }
        >
          <Trans
            i18nKey="devices.applyToAllSources"
            values={{ value0: deviceType || t("devices.sameType") }}
          />
        </button>
      </div>
    </section>
  );
}
