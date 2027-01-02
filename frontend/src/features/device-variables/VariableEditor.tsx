import { codeLabel } from "../../shared/codeLabel";
import {
  VariableRevisionState,
  VariableEvaluationStatus,
  VariableOrigin,
  VariableCalculationMode,
} from "./variableContract";
import {
  VariableCalculationFields,
  type VariableField,
  type VariableInputDraft,
} from "./VariableCalculationFields";
import { TelemetryFieldType } from "../../telemetry/telemetryFieldContract";
import { Trans, useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import type { DataSource, Device } from "../../devices/devicesApi";
import { getTelemetryFields } from "../../telemetry/telemetryFieldsApi";
import { affine, parseExpression } from "./expressions";
import * as api from "./variablesApi";
import { VariableHistory } from "./VariableHistory";
import { VariableRollout } from "./VariableRollout";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

export function VariableEditor({ device, sources }: { device: Device; sources: DataSource[] }) {
  const { t } = useTranslation();
  const [sourceId, setSourceId] = useState(sources.length === 1 ? sources[0].id : "");
  const source = sources.find((item) => item.id === sourceId);
  const [definitions, setDefinitions] = useState<api.VariableDefinition[]>([]);
  const [detail, setDetail] = useState<api.VariableDetail | null>(null);
  const [fields, setFields] = useState<VariableField[]>([]);
  const [key, setKey] = useState("chamberTemperature"),
    [label, setLabel] = useState(t("features.chamberTemperature"));
  const [unit, setUnit] = useState("C"),
    [mode, setMode] = useState<VariableCalculationMode>(VariableCalculationMode.SCALE);
  const [scale, setScale] = useState(0.1),
    [offset, setOffset] = useState(-0.8);
  const [expression, setExpression] = useState("x * 0.1 - 0.8");
  const [inputs, setInputs] = useState<VariableInputDraft[]>([
    { alias: "x", path: "", sample: 235 },
  ]);
  const [bindingState, setBindingState] = useState<api.BindingStatus | null>(null);
  const [preview, setPreview] = useState<{ signature: string; result: api.PreviewResult } | null>(
    null,
  );
  const [message, setMessage] = useState(""),
    [busy, setBusy] = useState(false),
    [refresh, setRefresh] = useState(0);
  const revision = detail?.revisions[detail.revisions.length - 1];
  const signature = JSON.stringify([
    detail?.definition.id,
    revision?.digest,
    sourceId,
    key,
    label,
    unit,
    mode,
    scale,
    offset,
    expression,
    inputs,
  ]);
  const currentSignature = useRef(signature);
  currentSignature.current = signature;
  useTriggeredEffect([refresh], [device.type], () => {
    const controller = new AbortController();
    void api
      .listVariables(device.type, controller.signal)
      .then(setDefinitions)
      .catch((error) => {
        if (!controller.signal.aborted) setMessage(String(error));
      });
    return () => controller.abort();
  });
  useTriggeredEffect([refresh], [device.id, source], () => {
    setBindingState(null);
    setFields([]);
    setPreview(null);
    if (!source) return;
    let active = true;
    const policy = source.mapping?.telemetryPolicy as
      | {
          fields?: {
            path: string;
            key: string;
            label: string;
            type: string;
            unit: string;
            store: boolean;
          }[];
        }
      | undefined;
    if (policy)
      setFields(
        (policy.fields ?? []).filter(
          (field) => field.type === TelemetryFieldType.NUMBER && field.store,
        ),
      );
    else
      void getTelemetryFields(device.id, source.externalId)
        .then((items) => {
          if (active)
            setFields(
              items
                .filter((item) => item.type === TelemetryFieldType.NUMBER)
                .map((item) => ({ ...item, path: item.key })),
            );
        })
        .catch((error) => {
          if (active) setMessage(String(error));
        });
    void api
      .bindingStatus(device.id, source.id)
      .then((value) => {
        if (active) setBindingState(value);
      })
      .catch((error) => {
        if (active) setMessage(String(error));
      });
    return () => {
      active = false;
    };
  });

  function draft(): api.VariableDraft {
    const metadata = Object.fromEntries(
      inputs.map((item) => {
        const field = fields.find((candidate) => candidate.path === item.path);
        if (!field || !item.alias || !Number.isFinite(item.sample))
          throw new Error(t("features.selectARetainedNumericFieldAndAFinitePreviewValue"));
        return [item.alias, { unit: field.unit, minimum: null, maximum: null }];
      }),
    );
    if (Object.keys(metadata).length !== inputs.length)
      throw new Error(t("features.inputAliasesMustBeDistinct"));
    const ast =
      mode === VariableCalculationMode.SAVED && revision
        ? revision.contract.expression
        : mode === VariableCalculationMode.SCALE
          ? affine(scale, offset, metadata.x?.unit ?? "", unit)
          : parseExpression(expression);
    return {
      key,
      label,
      origin: VariableOrigin.DERIVED,
      unit,
      inputs: metadata,
      expression: ast,
      minimum: null,
      maximum: null,
      expectedVersion: detail?.definition.version ?? null,
    };
  }
  function matchesSaved() {
    if (!revision) return false;
    try {
      const candidate = draft(),
        saved = revision.contract;
      return (
        candidate.key === saved.key &&
        candidate.label === saved.label &&
        candidate.unit === saved.unit &&
        JSON.stringify(candidate.inputs) === JSON.stringify(saved.inputs) &&
        JSON.stringify(candidate.expression) === JSON.stringify(saved.expression)
      );
    } catch {
      return false;
    }
  }
  async function act(work: () => Promise<void>) {
    setBusy(true);
    setMessage("");
    try {
      await work();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  }
  async function choose(id: string) {
    setPreview(null);
    if (!id) {
      setDetail(null);
      setMode(VariableCalculationMode.SCALE);
      return;
    }
    const loaded = await api.variableDetail(device.type, id);
    const contract = loaded.revisions[loaded.revisions.length - 1].contract;
    setDetail(loaded);
    setKey(contract.key);
    setLabel(contract.label);
    setUnit(contract.unit);
    setMode(VariableCalculationMode.SAVED);
    const binding = bindingState?.bindings.find((item) => item.variableId === id);
    setInputs(
      Object.keys(contract.inputs).map((alias) => ({
        alias,
        path: binding?.inputPaths[alias] ?? "",
        sample: 235,
      })),
    );
  }
  const bound = bindingState?.bindings.find((item) => item.variableId === detail?.definition.id);
  const published = revision?.state === VariableRevisionState.PUBLISHED;
  const freshPreview =
    preview?.signature === signature && preview.result.status === VariableEvaluationStatus.OK;
  const unchanged = matchesSaved();
  return (
    <div className="form-stack">
      <section className="panel">
        <h2>
          <Trans i18nKey="features.variablesFor2" values={{ value0: codeLabel(device.type) }} />
        </h2>
        <p>{t("features.definitionsAreSharedByThisAccountSDeviceTypeChoose")}</p>
        {message ? <p role="status">{message}</p> : null}
        <fieldset disabled={busy}>
          <div className="form-grid">
            <label>
              {t("devices.source")}{" "}
              <select
                aria-label={t("features.variableSource")}
                value={sourceId}
                onChange={(event) => setSourceId(event.target.value)}
              >
                <option value="">{t("features.chooseSource")}</option>
                {sources.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.externalId}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("features.variable")}{" "}
              <select
                aria-label={t("features.variableDefinition")}
                value={detail?.definition.id ?? ""}
                onChange={(event) => void act(() => choose(event.target.value))}
              >
                <option value="">{t("features.newVariable")}</option>
                {definitions.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.label}
                    {item.archived ? t("features.archived2") : ""}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("features.key")}{" "}
              <input
                value={key}
                disabled={!!detail}
                onChange={(event) => setKey(event.target.value)}
              />
            </label>
            <label>
              {t("design.name")}{" "}
              <input
                value={label}
                maxLength={80}
                onChange={(event) => setLabel(event.target.value)}
              />
            </label>
            <label>
              {t("features.outputUnit")}{" "}
              <select
                value={unit}
                disabled={!!detail}
                onChange={(event) => setUnit(event.target.value)}
              >
                {[
                  "C",
                  "F",
                  "K",
                  "V",
                  "A",
                  "W",
                  "Wh",
                  "kWh",
                  "%",
                  "ratio",
                  "s",
                  "h",
                  "km/h",
                  "mm/s",
                  "dBm",
                  "",
                ].map((value) => (
                  <option key={value} value={value}>
                    {value || t("features.noUnit")}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("features.calculation")}{" "}
              <select
                value={mode}
                onChange={(event) => {
                  const next = event.target.value as VariableCalculationMode;
                  setMode(next);
                  if (next === VariableCalculationMode.SCALE)
                    setInputs((prior) => [{ ...prior[0], alias: "x" }]);
                }}
              >
                <option value={VariableCalculationMode.SCALE}>
                  {t("features.scaleConvertUnitsAndApplyOffset")}
                </option>
                <option value={VariableCalculationMode.EXPRESSION}>
                  {t("features.arithmeticExpression")}
                </option>
                {revision ? (
                  <option value={VariableCalculationMode.SAVED}>
                    {t("features.savedExpression")}
                  </option>
                ) : null}
              </select>
            </label>
          </div>
          <VariableCalculationFields
            mode={mode}
            scale={scale}
            offset={offset}
            expression={expression}
            savedExpression={revision?.contract.expression}
            inputs={inputs}
            fields={fields}
            onScale={setScale}
            onOffset={setOffset}
            onExpression={setExpression}
            onInputs={setInputs}
          />
          <p>{t("features.inputsAreValuesAfterProtocolDecodingAnExistingModbusScale")}</p>
          <div className="action-row">
            <button
              className="ghost-button"
              type="button"
              disabled={!source || detail?.definition.archived}
              onClick={() =>
                void act(async () => {
                  const saved = await api.saveVariable(device.type, draft(), detail?.definition.id);
                  setDetail(saved);
                  setMode(VariableCalculationMode.SAVED);
                  setPreview(null);
                  setRefresh((value) => value + 1);
                  setMessage(t("features.draftSavedCheckItWithSampleDataBeforePublishing"));
                })
              }
            >
              {t("features.saveDraft")}
            </button>
            <button
              className="ghost-button"
              type="button"
              disabled={!revision || !source || !unchanged || detail?.definition.archived}
              onClick={() =>
                void act(async () => {
                  if (!revision) return;
                  const captured = signature;
                  const result = await api.previewVariable(
                    device.id,
                    sourceId,
                    revision.contract,
                    Object.fromEntries(inputs.map((item) => [item.alias, item.sample])),
                  );
                  if (currentSignature.current === captured)
                    setPreview({ signature: captured, result });
                })
              }
            >
              {t("features.previewCalculation")}
            </button>
            <button
              className="ghost-button"
              type="button"
              disabled={!freshPreview || !unchanged || published || detail?.definition.archived}
              onClick={() =>
                void act(async () => {
                  if (!detail || !revision) return;
                  setDetail(
                    await api.publishVariable(
                      device.type,
                      detail.definition.id,
                      detail.definition.version,
                      revision.revision,
                    ),
                  );
                  setPreview(null);
                  setRefresh((value) => value + 1);
                  setMessage(t("features.revisionPublishedActivateItOnTheSelectedSourceWhen"));
                })
              }
            >
              {t("features.publishRevision")}
            </button>
            <button
              className="ghost-button"
              type="button"
              disabled={!published || !source || !unchanged || detail?.definition.archived}
              onClick={() =>
                void act(async () => {
                  if (!detail || !revision) return;
                  await api.bindVariable(
                    device.id,
                    sourceId,
                    detail.definition.id,
                    revision.revision,
                    bound?.version ?? 0,
                    Object.fromEntries(inputs.map((item) => [item.alias, item.path])),
                  );
                  setRefresh((value) => value + 1);
                  setMessage(
                    t("features.activationRequestedWaitingForProcessingConfigurationAndANew"),
                  );
                })
              }
            >
              {t("features.activateOnThisSource")}
            </button>
          </div>
          {preview?.signature === signature ? (
            <div role="status">
              <strong>
                {preview.result.status === VariableEvaluationStatus.OK
                  ? `${preview.result.value} ${preview.result.unit}`
                  : codeLabel(preview.result.status)}
              </strong>
              <p>{preview.result.steps.map((step) => `${step.value} ${step.unit}`).join(" → ")}</p>
            </div>
          ) : preview ? (
            <p>{t("features.previewIsStaleCheckTheCurrentInputsAgain")}</p>
          ) : null}
          {detail ? (
            <div className="action-row">
              <button
                className="ghost-button"
                type="button"
                disabled={!published || !source || detail.definition.archived}
                onClick={() =>
                  void act(async () => {
                    if (!revision || !source) return;
                    await api.setVariableDefault(
                      device.type,
                      detail.definition.id,
                      detail.definition.version,
                      revision.revision,
                      source.sourceType,
                      Object.fromEntries(inputs.map((item) => [item.alias, item.path])),
                    );
                    const outcomes = await api.reconcileVariableDefault(
                      device.type,
                      detail.definition.id,
                    );
                    setDetail(await api.variableDetail(device.type, detail.definition.id));
                    setRefresh((value) => value + 1);
                    setMessage(
                      t("features.typeDefaultSavedValue", {
                        value0:
                          outcomes
                            .map(
                              (item) =>
                                `${item.deviceId}: ${codeLabel(item.status)}${item.diagnostic ? ` — ${item.diagnostic}` : ""}`,
                            )
                            .join("; ") ||
                          t("features.existingBindingsRemainPinnedFutureEligibleSourcesInheritThe"),
                      }),
                    );
                  })
                }
              >
                {t("features.useForNewUnboundSourcesOfThisType")}
              </button>
              <button
                className="ghost-button"
                type="button"
                disabled={!bound?.enabled}
                onClick={() =>
                  void act(async () => {
                    if (!bound) return;
                    await api.bindVariable(
                      device.id,
                      sourceId,
                      detail.definition.id,
                      bound.revision,
                      bound.version,
                      bound.inputPaths,
                      false,
                    );
                    setRefresh((value) => value + 1);
                  })
                }
              >
                {t("features.disableSourceCalculation")}
              </button>
              <button
                className="ghost-button"
                type="button"
                disabled={detail.definition.archived}
                onClick={() =>
                  void act(async () => {
                    await api.archiveVariable(
                      device.type,
                      detail.definition.id,
                      detail.definition.version,
                    );
                    setDetail(await api.variableDetail(device.type, detail.definition.id));
                    setRefresh((value) => value + 1);
                  })
                }
              >
                {t("features.archiveVariableKeepHistory")}
              </button>
            </div>
          ) : null}
        </fieldset>
      </section>
      {published && revision && detail && !detail.definition.archived && source ? (
        <VariableRollout
          key={`${detail.definition.id}:${revision.revision}`}
          type={device.type}
          variableId={detail.definition.id}
          revision={revision.revision}
          inputPaths={Object.fromEntries(inputs.map((item) => [item.alias, item.path]))}
        />
      ) : null}
      <VariableHistory
        deviceId={device.id}
        sourceId={sourceId}
        desiredGeneration={bindingState?.desiredGeneration ?? 0}
        bindings={bindingState?.bindings ?? []}
        refreshKey={refresh}
      />
    </div>
  );
}
